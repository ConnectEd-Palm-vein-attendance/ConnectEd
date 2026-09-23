using System.Collections.ObjectModel;
using System.Windows;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using CommunityToolkit.Mvvm.ComponentModel;
using CommunityToolkit.Mvvm.Input;
using ConnectEd.Palm.Data;
using ConnectEd.Palm.Interop;
using ConnectEd.Palm.Palm;

namespace ConnectEd.Palm.ViewModels;

public enum ResultKind { None, Success, Failure, Info }

public partial class MainViewModel : ObservableObject
{
    private readonly PalmService _service;
    private readonly PalmDatabase _db;
    private readonly Action<Action> _toUi;

    private WriteableBitmap? _bitmap;
    private CancellationTokenSource? _identifyLoopCts;

    public MainViewModel(PalmService service, PalmDatabase db)
    {
        _service = service;
        _db = db;
        _toUi = a => Application.Current.Dispatcher.BeginInvoke(a);

        _service.FrameReady += OnFrameReady;
        _service.Tracking += (_, t) => _toUi(() => ApplyTracking(t));
        _service.StateChanged += (_, s) => _toUi(() => DeviceState = s);
        _service.Log += (_, m) => _toUi(() => AppendLog(m));
    }

    // ---- Observable state ---------------------------------------------------

    [ObservableProperty] private ImageSource? _previewImage;
    [ObservableProperty] private PalmDeviceState _deviceState = PalmDeviceState.Disconnected;
    [ObservableProperty] private int _distanceMm;
    [ObservableProperty] private double _zoneFraction;                       // 0..1 position on the meter
    [ObservableProperty] private PalmPosition _palmPosition = PalmPosition.None;
    [ObservableProperty] private bool _palmInZone;
    [ObservableProperty] private string _positionAction = "";                // RAISE / LOWER / HOLD STILL
    [ObservableProperty] private string _palmGuidance = "Connect the scanner to begin.";
    [ObservableProperty] private bool _isBusy;
    [ObservableProperty] private int _enrollProgress;
    [ObservableProperty] private string _resultText = "";
    [ObservableProperty] private ResultKind _resultKind = ResultKind.None;
    [ObservableProperty] private string _sdkVersion = "";
    [ObservableProperty] private bool _continuousIdentify;
    [ObservableProperty] private EnrolledUser? _selectedUser;

    public ObservableCollection<EnrolledUser> Users { get; } = new();
    public ObservableCollection<string> ActivityLog { get; } = new();

    public bool IsConnected => DeviceState is not (PalmDeviceState.Disconnected or PalmDeviceState.Connecting or PalmDeviceState.Faulted);

    partial void OnDeviceStateChanged(PalmDeviceState value)
    {
        OnPropertyChanged(nameof(IsConnected));
        OnPropertyChanged(nameof(CanEnrol));
        ConnectCommand.NotifyCanExecuteChanged();
        DisconnectCommand.NotifyCanExecuteChanged();
        IdentifyOnceCommand.NotifyCanExecuteChanged();
        ToggleContinuousIdentifyCommand.NotifyCanExecuteChanged();
        PalmGuidance = value switch
        {
            PalmDeviceState.Disconnected => "Disconnected.",
            PalmDeviceState.Connecting => "Connecting to the scanner…",
            PalmDeviceState.Ready => "Ready. Present a palm ~10 cm above the sensor.",
            PalmDeviceState.Enrolling => "Enrolling — hold still, then lift and re-place your palm.",
            PalmDeviceState.Identifying => "Identifying…",
            PalmDeviceState.Faulted => "Scanner error. See the activity log.",
            _ => "",
        };
    }

    // ---- Lifecycle --------------------------------------------------------

    public async Task InitialiseAsync()
    {
        Users.Clear();
        foreach (var u in _db.GetAll())
            Users.Add(u);

        var open = await _service.StartAsync();
        SdkVersion = open.SdkVersion;
        AppendLog(open.Message);
        if (!open.Success)
        {
            SetResult(ResultKind.Failure, open.Message);
            return;
        }

        int loaded = 0;
        foreach (var u in Users.Where(u => u.Template.Length > 0))
        {
            await _service.AddUserAsync(u.UserId, u.Template);
            loaded++;
        }
        AppendLog($"Loaded {loaded} template(s) into the matcher.");
    }

    public void Shutdown()
    {
        _identifyLoopCts?.Cancel();
        _service.Stop();
    }

    // ---- Commands --------------------------------------------------------

    [RelayCommand(CanExecute = nameof(CanConnect))]
    private async Task ConnectAsync() => await InitialiseAsync();
    private bool CanConnect() => !IsConnected && DeviceState != PalmDeviceState.Connecting;

    [RelayCommand(CanExecute = nameof(IsConnected))]
    private void Disconnect()
    {
        _identifyLoopCts?.Cancel();
        _service.Stop();
        Users.Clear();
        foreach (var u in _db.GetAll()) Users.Add(u);
    }

    public async Task<bool> EnrollAsync(string name)
    {
        if (IsBusy || !IsConnected) return false;
        if (string.IsNullOrWhiteSpace(name)) { SetResult(ResultKind.Failure, "Enter a name."); return false; }
        if (_db.NameExists(name)) { SetResult(ResultKind.Failure, $"“{name}” is already enrolled."); return false; }

        IsBusy = true;
        EnrollProgress = 0;
        SetResult(ResultKind.Info, $"Enrolling {name}…");
        try
        {
            var progress = new Progress<int>(n => EnrollProgress = n);
            var result = await _service.EnrollAsync(progress, CancellationToken.None);
            if (!result.Success || result.Template is null)
            {
                SetResult(ResultKind.Failure, result.Message);
                return false;
            }

            int id = _db.NextUserId();
            var user = new EnrolledUser
            {
                UserId = id,
                Name = name.Trim(),
                Template = result.Template,
                AlgoVersion = SdkVersion,
                CreatedUtc = DateTime.UtcNow,
            };
            _db.Add(user);
            Users.Add(user);
            await _service.AddUserAsync(id, result.Template);

            SetResult(ResultKind.Success, $"Enrolled {user.Name} (quality {result.Quality}).");
            return true;
        }
        catch (Exception ex)
        {
            SetResult(ResultKind.Failure, ex.Message);
            return false;
        }
        finally
        {
            IsBusy = false;
            EnrollProgress = 0;
        }
    }

    [RelayCommand(CanExecute = nameof(CanOperate))]
    private async Task IdentifyOnceAsync()
    {
        IsBusy = true;
        try
        {
            SetResult(ResultKind.Info, "Present your palm…");
            var r = await _service.IdentifyAsync(CancellationToken.None);
            ShowIdentify(r);
        }
        finally { IsBusy = false; }
    }

    [RelayCommand(CanExecute = nameof(IsConnected))]
    private async Task ToggleContinuousIdentifyAsync()
    {
        if (ContinuousIdentify)
        {
            _identifyLoopCts?.Cancel();
            ContinuousIdentify = false;
            SetResult(ResultKind.None, "");
            return;
        }

        ContinuousIdentify = true;
        _identifyLoopCts = new CancellationTokenSource();
        var ct = _identifyLoopCts.Token;
        SetResult(ResultKind.Info, "Continuous identify running…");

        try
        {
            while (!ct.IsCancellationRequested)
            {
                var r = await _service.IdentifyAsync(ct);
                ShowIdentify(r);
                await Task.Delay(r.Matched ? 1500 : 300, ct);
            }
        }
        catch (OperationCanceledException) { }
        finally { ContinuousIdentify = false; }
    }

    [RelayCommand(CanExecute = nameof(CanModifySelected))]
    private async Task DeleteSelectedAsync()
    {
        if (SelectedUser is null) return;
        int id = SelectedUser.UserId;
        string name = SelectedUser.Name;
        _db.Remove(id);
        Users.Remove(SelectedUser);
        await _service.RemoveUserAsync(id);
        SetResult(ResultKind.Info, $"Removed {name}.");
    }

    [RelayCommand(CanExecute = nameof(IsConnected))]
    private async Task ClearAllAsync()
    {
        _db.Clear();
        Users.Clear();
        await _service.ClearUsersAsync();
        SetResult(ResultKind.Info, "All enrolments cleared.");
    }

    private bool CanOperate() => IsConnected && !IsBusy;
    private bool CanModifySelected() => SelectedUser is not null && !IsBusy;

    partial void OnIsBusyChanged(bool value)
    {
        IdentifyOnceCommand.NotifyCanExecuteChanged();
        DeleteSelectedCommand.NotifyCanExecuteChanged();
        OnPropertyChanged(nameof(CanEnrol));
    }

    /// <summary>Gate for the "Enrol" button in the view (bound via IsEnabled).</summary>
    public bool CanEnrol => IsConnected && !IsBusy;

    partial void OnSelectedUserChanged(EnrolledUser? value) => DeleteSelectedCommand.NotifyCanExecuteChanged();

    // ---- Event handlers -------------------------------------------------

    private void OnFrameReady(object? sender, PalmFrame frame)
    {
        _toUi(() =>
        {
            _bitmap ??= new WriteableBitmap(frame.Width, frame.Height, 96, 96, PixelFormats.Gray8, null);
            _bitmap.WritePixels(new System.Windows.Int32Rect(0, 0, frame.Width, frame.Height), frame.Gray8, frame.Width, 0);
            if (!ReferenceEquals(PreviewImage, _bitmap)) PreviewImage = _bitmap;
        });
    }

    private void ApplyTracking(PalmTracking t)
    {
        DistanceMm = t.DistanceMm;
        ZoneFraction = t.ZoneFraction;
        PalmPosition = t.Position;
        PalmInZone = t.InZone;

        (PositionAction, PalmGuidance) = t.Position switch
        {
            PalmPosition.None => ("", "Hold your palm flat over the sensor."),
            PalmPosition.TooClose => ("RAISE", "Too close — raise your palm."),
            PalmPosition.TooFar => ("LOWER", "Too far — lower your palm."),
            PalmPosition.Good => ("HOLD STILL", "In position — hold still."),
            _ => (PositionAction, PalmGuidance),
        };
    }

    private void ShowIdentify(IdentifyResult r)
    {
        if (r.Matched)
        {
            var name = Users.FirstOrDefault(u => u.UserId == r.UserId)?.Name ?? $"user {r.UserId}";
            SetResult(ResultKind.Success, $"✔ {name}  ·  score {r.Score:0.#}");
        }
        else
        {
            SetResult(ResultKind.Failure, r.Message);
        }
    }

    private void SetResult(ResultKind kind, string text)
    {
        ResultKind = kind;
        ResultText = text;
        if (!string.IsNullOrEmpty(text)) AppendLog(text);
    }

    private void AppendLog(string message)
    {
        ActivityLog.Insert(0, $"{DateTime.Now:HH:mm:ss}  {message}");
        while (ActivityLog.Count > 200) ActivityLog.RemoveAt(ActivityLog.Count - 1);
    }
}
