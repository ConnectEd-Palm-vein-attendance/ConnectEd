using System.Collections.Concurrent;
using System.Diagnostics;
using System.Runtime.InteropServices;
using ConnectEd.Palm.Interop;

namespace ConnectEd.Palm.Palm;

/// <summary>
/// Owns the palm-vein device on a single dedicated worker thread. Every call into
/// <c>JXPalmAPI.dll</c> happens on that thread; callers interact through async methods and
/// events that are raised back on the thread pool (the view-model marshals to the UI).
/// </summary>
public sealed class PalmService : IDisposable
{
    private readonly record struct Job(Func<CancellationToken, object?> Work, TaskCompletionSource<object?> Completion, CancellationToken Token);

    private readonly ConcurrentQueue<Job> _jobs = new();
    private readonly ManualResetEventSlim _stop = new(false);
    private readonly object _gate = new();

    private Thread? _worker;
    private IntPtr _handle = IntPtr.Zero;
    private readonly IntPtr[] _rawSlots = new IntPtr[JXPalmNative.EnrollCaptureCount];

    private readonly byte[] _previewBuffer = new byte[JXPalmNative.ImageSize];
    private readonly int[] _distanceWindow = new int[5];
    private int _distanceWindowCount;
    private int _distanceWindowIndex;
    private int _lastDistanceMm = 999;
    private bool _previewSupported = true;
    private int _previewFailStreak;

    public PalmDeviceState State { get; private set; } = PalmDeviceState.Disconnected;
    public string SdkVersion { get; private set; } = "";

    public event EventHandler<PalmFrame>? FrameReady;
    public event EventHandler<PalmTracking>? Tracking;
    public event EventHandler<PalmDeviceState>? StateChanged;
    public event EventHandler<string>? Log;

    // -------------------------------------------------------------------------
    // Lifecycle
    // -------------------------------------------------------------------------

    public Task<DeviceOpenResult> StartAsync()
    {
        lock (_gate)
        {
            if (_worker is { IsAlive: true })
                return Task.FromResult(new DeviceOpenResult(true, -1, SdkVersion, "Already running"));

            _stop.Reset();
            var tcs = new TaskCompletionSource<DeviceOpenResult>(TaskCreationOptions.RunContinuationsAsynchronously);
            _worker = new Thread(() => WorkerLoop(tcs))
            {
                Name = "PalmDevice",
                IsBackground = true,
            };
            _worker.SetApartmentState(ApartmentState.MTA);
            _worker.Start();
            return tcs.Task;
        }
    }

    public void Stop()
    {
        _stop.Set();
        _worker?.Join(TimeSpan.FromSeconds(5));
        _worker = null;
    }

    public void Dispose() => Stop();

    // -------------------------------------------------------------------------
    // Operations (all marshalled onto the worker thread)
    // -------------------------------------------------------------------------

    public Task<EnrollResult> EnrollAsync(IProgress<int> capturesDone, CancellationToken ct) =>
        RunOnWorker(token => (object?)Enroll(capturesDone, token), ct).ContinueWith(t => (EnrollResult)t.Result!, ct);

    public Task<IdentifyResult> IdentifyAsync(CancellationToken ct) =>
        RunOnWorker(token => (object?)Identify(token), ct).ContinueWith(t => (IdentifyResult)t.Result!, ct);

    public Task<VerifyResult> VerifyAsync(byte[] regTemplate, CancellationToken ct) =>
        RunOnWorker(token => (object?)Verify(regTemplate, token), ct).ContinueWith(t => (VerifyResult)t.Result!, ct);

    public Task AddUserAsync(int userId, byte[] regTemplate) =>
        RunOnWorker(_ => { Check(JXPalmNative.JXPalm_addUser(_handle, userId, Pad(regTemplate, JXPalmNative.PalmRegSize)), "addUser"); return (object?)null; }, CancellationToken.None);

    public Task RemoveUserAsync(int userId) =>
        RunOnWorker(_ => { JXPalmNative.JXPalm_delUser(_handle, userId); return (object?)null; }, CancellationToken.None);

    public Task ClearUsersAsync() =>
        RunOnWorker(_ => { JXPalmNative.JXPalm_clearUsers(_handle); return (object?)null; }, CancellationToken.None);

    public Task<int> UserCountAsync() =>
        RunOnWorker(_ => { int n = 0; JXPalmNative.JXPalm_getUserCount(_handle, ref n); return (object?)n; }, CancellationToken.None)
            .ContinueWith(t => (int)t.Result!);

    private Task<object?> RunOnWorker(Func<CancellationToken, object?> work, CancellationToken ct)
    {
        var tcs = new TaskCompletionSource<object?>(TaskCreationOptions.RunContinuationsAsynchronously);
        _jobs.Enqueue(new Job(work, tcs, ct));
        return tcs.Task;
    }

    // -------------------------------------------------------------------------
    // Worker thread
    // -------------------------------------------------------------------------

    private void WorkerLoop(TaskCompletionSource<DeviceOpenResult> startResult)
    {
        DeviceOpenResult open;
        try
        {
            open = OpenSdkAndDevice();
        }
        catch (Exception ex)
        {
            SetState(PalmDeviceState.Faulted);
            startResult.TrySetResult(new DeviceOpenResult(false, -1, "", ex.Message));
            return;
        }

        startResult.TrySetResult(open);
        if (!open.Success)
        {
            SetState(PalmDeviceState.Faulted);
            CloseSdkAndDevice();
            return;
        }

        for (int i = 0; i < _rawSlots.Length; i++)
            _rawSlots[i] = Marshal.AllocHGlobal(JXPalmNative.PalmRawSize);

        SetState(PalmDeviceState.Ready);
        var frameTimer = Stopwatch.StartNew();

        while (!_stop.IsSet)
        {
            if (_jobs.TryDequeue(out var job))
            {
                RunJob(job);
                continue;
            }

            if (frameTimer.ElapsedMilliseconds >= 60)
            {
                frameTimer.Restart();
                PumpPreview();
            }

            _stop.Wait(15);
        }

        for (int i = 0; i < _rawSlots.Length; i++)
        {
            if (_rawSlots[i] != IntPtr.Zero) Marshal.FreeHGlobal(_rawSlots[i]);
            _rawSlots[i] = IntPtr.Zero;
        }

        CloseSdkAndDevice();
        SetState(PalmDeviceState.Disconnected);
    }

    private void RunJob(Job job)
    {
        if (job.Token.IsCancellationRequested)
        {
            job.Completion.TrySetCanceled(job.Token);
            return;
        }

        bool wasIdentify = false;
        try
        {
            job.Completion.TrySetResult(job.Work(job.Token));
        }
        catch (OperationCanceledException)
        {
            job.Completion.TrySetCanceled(job.Token);
        }
        catch (Exception ex)
        {
            job.Completion.TrySetException(ex);
        }
        finally
        {
            if (State is PalmDeviceState.Enrolling or PalmDeviceState.Identifying)
                SetState(PalmDeviceState.Ready);
            _ = wasIdentify;
        }
    }

    private DeviceOpenResult OpenSdkAndDevice()
    {
        SetState(PalmDeviceState.Connecting);

        var verBuf = new byte[64];
        JXPalmNative.JXPalm_GetVersion(verBuf, verBuf.Length);
        SdkVersion = System.Text.Encoding.ASCII.GetString(verBuf).TrimEnd('\0', ' ');
        Emit($"SDK version: {(string.IsNullOrWhiteSpace(SdkVersion) ? "?" : SdkVersion)}");

        int init = JXPalmNative.JXPalm_Init(10000, ref _handle);
        if (!PalmCodes.IsOk(init) || _handle == IntPtr.Zero)
            return new DeviceOpenResult(false, -1, SdkVersion, $"JXPalm_Init: {PalmCodes.Describe(init)}");

        int count = 0;
        JXPalmNative.JXPalm_GetDeviceCount(ref count);
        Emit($"Devices detected: {count}");
        if (count <= 0)
            return new DeviceOpenResult(false, -1, SdkVersion, "No palm-vein device detected. Check the USB cable and the WinUSB (Zadig) driver.");

        foreach (int index in new[] { JXPalmNative.DeviceIndexPv915, JXPalmNative.DeviceIndexPv910A, JXPalmNative.DeviceIndexPv910B })
        {
            int ret = JXPalmNative.JXPalm_OpenDevice(index, _handle);
            if (PalmCodes.IsOk(ret))
            {
                Emit($"Opened device (index {index}).");
                SetStream(true);
                return new DeviceOpenResult(true, index, SdkVersion, $"Connected (index {index})");
            }
            Emit($"OpenDevice(index {index}) -> {PalmCodes.Describe(ret)}");
        }

        return new DeviceOpenResult(false, -1, SdkVersion, "Device present but could not be opened.");
    }

    private void CloseSdkAndDevice()
    {
        try
        {
            if (_handle != IntPtr.Zero)
            {
                SetStream(false);
                JXPalmNative.JXPalm_CloseDevice(_handle);
                JXPalmNative.JXPalm_Terminate(_handle);
            }
        }
        catch { /* shutting down */ }
        finally { _handle = IntPtr.Zero; }
    }

    private void SetStream(bool on)
    {
        var value = new byte[] { (byte)(on ? 1 : 0) };
        int size = 1;
        JXPalmNative.JXPalm_SetParameter(_handle, JXPalmNative.ParamStream, value, ref size);
    }

    // -------------------------------------------------------------------------
    // Preview
    // -------------------------------------------------------------------------

    private void PumpPreview()
    {
        // Distance readout works even when there is no live image, so poll it every tick.
        int dist = 0;
        if (PalmCodes.IsOk(JXPalmNative.JXPalm_GetPalmHeight(_handle, ref dist)))
            _lastDistanceMm = SmoothDistance(dist);

        int shownMm = _lastDistanceMm >= PalmZone.NoPalmMm ? 0 : _lastDistanceMm;
        var pos = PalmZone.Classify(_lastDistanceMm);
        Tracking?.Invoke(this, new PalmTracking(shownMm, pos, PalmZone.Fraction(_lastDistanceMm)));

        if (!_previewSupported) return;

        int ret = JXPalmNative.JXPalm_GetImg(_handle, _previewBuffer, _previewBuffer.Length);
        if (ret == -5) // unsupported on this firmware
        {
            _previewSupported = false;
            Emit("Live preview not supported by this firmware; frames will show during capture.");
            return;
        }

        if (!PalmCodes.IsOk(ret))
        {
            if (++_previewFailStreak == 60)
                Emit($"Idle preview: {PalmCodes.Describe(ret)} — frames will appear during capture.");
            return;
        }

        _previewFailStreak = 0;
        var copy = new byte[JXPalmNative.ImageSize];
        Buffer.BlockCopy(_previewBuffer, 0, copy, 0, copy.Length);
        FrameReady?.Invoke(this, new PalmFrame(copy, JXPalmNative.ImageWidth, JXPalmNative.ImageHeight, Classify(_lastDistanceMm), _lastDistanceMm));
    }

    private static PalmPosition Classify(int mm) => PalmZone.Classify(mm);

    /// <summary>Median of the last few <c>JXPalm_GetPalmHeight</c> samples (the reading carries ~±10 mm noise).</summary>
    private int SmoothDistance(int sample)
    {
        _distanceWindow[_distanceWindowIndex] = sample;
        _distanceWindowIndex = (_distanceWindowIndex + 1) % _distanceWindow.Length;
        _distanceWindowCount = Math.Min(_distanceWindowCount + 1, _distanceWindow.Length);

        Span<int> sorted = stackalloc int[_distanceWindowCount];
        for (int i = 0; i < _distanceWindowCount; i++) sorted[i] = _distanceWindow[i];
        sorted.Sort();
        return sorted[_distanceWindowCount / 2];
    }

    // -------------------------------------------------------------------------
    // Enroll / Identify / Verify (worker thread)
    // -------------------------------------------------------------------------

    private EnrollResult Enroll(IProgress<int> progress, CancellationToken ct)
    {
        SetState(PalmDeviceState.Enrolling);

        var img = new byte[JXPalmNative.ImageSize];
        var raw = new byte[JXPalmNative.PalmRawSize];
        var ver = new byte[JXPalmNative.PalmVerSize];
        var roi = new int[8];

        int captured = 0;
        int bestQuality = 0;
        var deadline = Stopwatch.StartNew();

        while (captured < JXPalmNative.EnrollCaptureCount)
        {
            ct.ThrowIfCancellationRequested();
            if (deadline.Elapsed > TimeSpan.FromSeconds(45))
                return new EnrollResult(false, null, bestQuality, "Timed out. Hold your palm flat, ~10 cm above the sensor.");

            int rawSize = raw.Length, verSize = ver.Length, quality = 0;
            int ret = JXPalmNative.JXPalm_CapturePalmImageAndTemplate(
                _handle, img, img.Length, JXPalmNative.CaptureRaw,
                raw, ref rawSize, ver, ref verSize, ref quality, roi);

            PublishCaptureFrame(img);

            if (PalmCodes.IsOk(ret) && quality >= JXPalmNative.EnrollQualityMin)
            {
                Marshal.Copy(raw, 0, _rawSlots[captured], rawSize);
                captured++;
                bestQuality = Math.Max(bestQuality, quality);
                progress.Report(captured);
                Emit($"Enrol capture {captured}/{JXPalmNative.EnrollCaptureCount} (quality {quality}).");
                Thread.Sleep(250); // let the user re-seat the palm
            }
            else if (!PalmCodes.IsTransient(ret) && !PalmCodes.IsOk(ret))
            {
                return new EnrollResult(false, null, bestQuality, PalmCodes.Describe(ret));
            }
            else
            {
                Thread.Sleep(40);
            }
        }

        var reg = new byte[JXPalmNative.PalmRegSize];
        int regSize = reg.Length;
        int merge = JXPalmNative.JXPalm_MergeTemplates(_handle, _rawSlots, JXPalmNative.EnrollCaptureCount, reg, ref regSize);
        if (!PalmCodes.IsOk(merge))
            return new EnrollResult(false, null, bestQuality, $"Merge failed: {PalmCodes.Describe(merge)}");

        var template = new byte[regSize];
        Buffer.BlockCopy(reg, 0, template, 0, regSize);
        return new EnrollResult(true, template, bestQuality, "Enrolled.");
    }

    private IdentifyResult Identify(CancellationToken ct)
    {
        SetState(PalmDeviceState.Identifying);
        var (ok, ver, msg) = CaptureVerifyFeature(ct);
        if (!ok) return new IdentifyResult(false, 0, 0, msg);

        int id = 0;
        float score = 0;
        int ret = JXPalmNative.JXPalm_identity(_handle, ver, ref id, ref score);
        if (!PalmCodes.IsOk(ret))
            return new IdentifyResult(false, 0, 0, PalmCodes.Describe(ret));

        bool matched = id > 0 && score >= JXPalmNative.MatchThreshold;
        return new IdentifyResult(matched, id, score, matched ? $"Matched user {id} (score {score:0.#})" : $"No match (best {score:0.#})");
    }

    private VerifyResult Verify(byte[] regTemplate, CancellationToken ct)
    {
        SetState(PalmDeviceState.Identifying);
        var (ok, ver, msg) = CaptureVerifyFeature(ct);
        if (!ok) return new VerifyResult(false, 0, msg);

        float score = 0;
        var reg = Pad(regTemplate, JXPalmNative.PalmRegSize);
        int ret = JXPalmNative.JXPalm_Verify(_handle, reg, regTemplate.Length, ver, ver.Length, ref score);
        if (!PalmCodes.IsOk(ret))
            return new VerifyResult(false, 0, PalmCodes.Describe(ret));

        bool matched = score >= JXPalmNative.MatchThreshold;
        return new VerifyResult(matched, score, matched ? $"Verified (score {score:0.#})" : $"Rejected (score {score:0.#})");
    }

    private (bool ok, byte[] ver, string msg) CaptureVerifyFeature(CancellationToken ct)
    {
        var img = new byte[JXPalmNative.ImageSize];
        var raw = new byte[JXPalmNative.PalmRawSize];
        var ver = new byte[JXPalmNative.PalmVerSize];
        var roi = new int[8];
        var deadline = Stopwatch.StartNew();

        while (deadline.Elapsed < TimeSpan.FromSeconds(12))
        {
            ct.ThrowIfCancellationRequested();
            int rawSize = raw.Length, verSize = ver.Length, quality = 0;
            int ret = JXPalmNative.JXPalm_CapturePalmImageAndTemplate(
                _handle, img, img.Length, JXPalmNative.CaptureVerify,
                raw, ref rawSize, ver, ref verSize, ref quality, roi);

            PublishCaptureFrame(img);

            if (PalmCodes.IsOk(ret))
            {
                var trimmed = new byte[verSize];
                Buffer.BlockCopy(ver, 0, trimmed, 0, verSize);
                return (true, trimmed, "captured");
            }
            if (!PalmCodes.IsTransient(ret))
                return (false, Array.Empty<byte>(), PalmCodes.Describe(ret));

            Thread.Sleep(40);
        }
        return (false, Array.Empty<byte>(), "No palm presented.");
    }

    private void PublishCaptureFrame(byte[] img)
    {
        var copy = new byte[JXPalmNative.ImageSize];
        Buffer.BlockCopy(img, 0, copy, 0, copy.Length);
        FrameReady?.Invoke(this, new PalmFrame(copy, JXPalmNative.ImageWidth, JXPalmNative.ImageHeight, Classify(_lastDistanceMm), _lastDistanceMm));
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private static byte[] Pad(byte[] src, int size)
    {
        if (src.Length == size) return src;
        var dst = new byte[size];
        Buffer.BlockCopy(src, 0, dst, 0, Math.Min(src.Length, size));
        return dst;
    }

    private static void Check(int code, string what)
    {
        if (!PalmCodes.IsOk(code))
            throw new InvalidOperationException($"{what}: {PalmCodes.Describe(code)}");
    }

    private void SetState(PalmDeviceState state)
    {
        if (State == state) return;
        State = state;
        StateChanged?.Invoke(this, state);
    }

    private void Emit(string message) => Log?.Invoke(this, message);
}
