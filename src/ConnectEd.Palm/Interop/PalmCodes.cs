namespace ConnectEd.Palm.Interop;

/// <summary>Human-readable text for the SDK's integer return codes (JXPalmAPI.h + vendor sample).</summary>
internal static class PalmCodes
{
    public const int Ok = 0;

    public static bool IsOk(int code) => code == Ok;

    /// <summary>True for capture results that just mean "no usable palm this frame" (not a hard fault).</summary>
    public static bool IsTransient(int code) => code is -8 or -13 or -15 or -30 or -31;

    public static string Describe(int code) => code switch
    {
        0 => "OK",
        -1 => "Operation failed",
        -2 => "Device not connected",
        -3 => "Null pointer",
        -4 => "Invalid parameter",
        -5 => "Interface not supported",
        -6 => "Algorithm library failed to initialise",
        -7 => "Invalid device handle",
        -8 => "No palm detected",
        -9 => "Out of memory",
        -13 => "Failed to extract template",
        -15 => "Bad template format",
        -16 => "Failed to add registration template to the store",
        -17 => "Template conversion failed",
        -18 => "Feature data to merge is invalid",
        -19 => "Failed to open device",
        -30 => "Palm too close",
        -31 => "Palm too far",
        -40 => "USB init failed",
        -41 => "USB permission error (WinUSB driver not installed for this device?)",
        -42 => "USB connection timeout",
        -43 => "USB packet error",
        -44 => "USB transfer error",
        -45 => "USB unknown error",
        -60 => "File not found",
        -1000 => "Dongle error",
        _ => $"Unknown error ({code})",
    };
}
