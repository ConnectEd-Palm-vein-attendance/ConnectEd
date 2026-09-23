using System.Runtime.InteropServices;

namespace ConnectEd.Palm.Interop;

/// <summary>
/// Raw P/Invoke surface for <c>JXPalmAPI.dll</c> (HFSecurity / JX palm-vein Windows SDK).
///
/// Signatures mirror the vendor's own C# sample (<c>VeinSDK.cs</c>) and <c>JXPalmAPI.h</c>.
/// The native calling convention is <c>__stdcall</c> (PVCALL) which is the P/Invoke default
/// (<see cref="CallingConvention.Winapi"/>) on Windows, so it is left implicit.
///
/// The DLL and its dependency <c>libusb-1.0.dll</c> are copied next to the executable by the
/// project file, so a bare file name resolves correctly.
/// </summary>
internal static class JXPalmNative
{
    private const string Dll = "JXPalmAPI.dll";

    // ---- Buffer sizes (JXPalmAPI.h) -------------------------------------------------
    public const int PalmRawSize = 102400; // raw feature, per capture
    public const int PalmVerSize = 40960;  // verification feature
    public const int PalmRegSize = 10240;  // registration (enrolment) template
    public const int ImageWidth = 480;
    public const int ImageHeight = 640;
    public const int ImageSize = ImageWidth * ImageHeight; // 8-bit greyscale

    // ---- Device indices (JXPalm_OpenDevice) ---------------------------------------
    public const int DeviceIndexPv910A = 0; // VID 0xA7A9 PID 0x0617
    public const int DeviceIndexPv910B = 1; // VID 0xA7A9 PID 0x0618
    public const int DeviceIndexPv915 = 2;  // VID 0xA7A9 PID 0x0619  <-- our module

    // ---- Capture types (JXPalm_CapturePalmImageAndTemplate) ----------------------
    public const int CaptureRaw = 1;    // raw feature, used while enrolling
    public const int CaptureVerify = 2; // verification feature, used while matching

    // ---- Parameter codes (JXPalm_SetParameter / JXPalm_GetParameter) -------------
    public const int ParamStream = 3001; // 1 = sensor/IR on, 0 = off  (set after open, clear before close)
    public const int ParamLed = 2004;    // RGB indicator colour on modules that have one

    // ---- Thresholds (JXPalmAPI.h) -----------------------------------------------
    public const float MatchThreshold = 65f; // score 0-100; >= 65 => same palm
    public const int EnrollQualityMin = 80;  // image quality score; >= 80 => usable
    public const int EnrollCaptureCount = 5; // raw features merged into one template

    // -----------------------------------------------------------------------------
    // SDK lifecycle
    // -----------------------------------------------------------------------------

    [DllImport(Dll)]
    public static extern int JXPalm_GetVersion(byte[] version, int size);

    /// <param name="maxUserNum">Capacity of the built-in 1:N store (0 = no 1:N, max 10000).</param>
    [DllImport(Dll)]
    public static extern int JXPalm_Init(int maxUserNum, ref IntPtr handle);

    [DllImport(Dll)]
    public static extern int JXPalm_Terminate(IntPtr handle);

    // -----------------------------------------------------------------------------
    // Device
    // -----------------------------------------------------------------------------

    [DllImport(Dll)]
    public static extern int JXPalm_GetDeviceCount(ref int deviceCount);

    [DllImport(Dll)]
    public static extern int JXPalm_OpenDevice(int index, IntPtr handle);

    [DllImport(Dll)]
    public static extern int JXPalm_CloseDevice(IntPtr handle);

    [DllImport(Dll)]
    public static extern int JXPalm_GetParameter(IntPtr handle, int paramCode, byte[] paramValue, ref int size);

    [DllImport(Dll)]
    public static extern int JXPalm_SetParameter(IntPtr handle, int paramCode, byte[] paramValue, ref int size);

    /// <param name="distanceMm">Palm distance in mm; &gt;= 400 means "no palm detected".</param>
    [DllImport(Dll)]
    public static extern int JXPalm_GetPalmHeight(IntPtr handle, ref int distanceMm);

    // -----------------------------------------------------------------------------
    // Capture / features
    // -----------------------------------------------------------------------------

    /// <summary>Grab a frame + extract features. <paramref name="captureType"/> is <see cref="CaptureRaw"/> or <see cref="CaptureVerify"/>.</summary>
    [DllImport(Dll)]
    public static extern int JXPalm_CapturePalmImageAndTemplate(
        IntPtr handle,
        byte[] imageBuffer, int imageBufferLen,
        int captureType,
        byte[] rawBuffer, ref int rawBufferSize,
        byte[] verifyBuffer, ref int verifyBufferSize,
        ref int quality,
        int[] palmRoi /* length 8 */);

    /// <summary>Live image only (no feature extraction) — used to drive the preview.</summary>
    [DllImport(Dll)]
    public static extern int JXPalm_GetImg(IntPtr handle, byte[] imageBuffer, int bufferSize);

    /// <summary>Similarity of a registration template vs a verification template. <paramref name="score"/> 0-100.</summary>
    [DllImport(Dll)]
    public static extern int JXPalm_Verify(
        IntPtr handle,
        byte[] regFeature, int regFeatureSize,
        byte[] verifyFeature, int verifyFeatureSize,
        ref float score);

    /// <summary>Merge <paramref name="rawCount"/> raw features (default 5) into one registration template.</summary>
    [DllImport(Dll)]
    public static extern int JXPalm_MergeTemplates(
        IntPtr handle,
        IntPtr[] rawFeatures, int rawCount,
        byte[] regFeature, ref int regFeatureSize);

    // -----------------------------------------------------------------------------
    // Built-in 1:N store (in memory only — persistence is the app's responsibility)
    // -----------------------------------------------------------------------------

    /// <param name="userId">Must be &gt; 0.</param>
    [DllImport(Dll)]
    public static extern int JXPalm_addUser(IntPtr handle, int userId, byte[] regFeature);

    [DllImport(Dll)]
    public static extern int JXPalm_delUser(IntPtr handle, int userId);

    [DllImport(Dll)]
    public static extern int JXPalm_clearUsers(IntPtr handle);

    [DllImport(Dll)]
    public static extern int JXPalm_getUserCount(IntPtr handle, ref int userCount);

    [DllImport(Dll)]
    public static extern int JXPalm_queryUser(IntPtr handle, int userId, byte[] regFeature);

    [DllImport(Dll)]
    public static extern int JXPalm_getUserList(IntPtr handle, int[] userIdList, ref int maxCount);

    /// <summary>1:N search of the built-in store. <paramref name="score"/> 0-100, >= 65 => match.</summary>
    [DllImport(Dll)]
    public static extern int JXPalm_identity(IntPtr handle, byte[] verifyFeature, ref int bestUserId, ref float score);
}
