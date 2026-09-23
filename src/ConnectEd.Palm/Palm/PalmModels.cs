namespace ConnectEd.Palm.Palm;

public enum PalmDeviceState
{
    Disconnected,
    Connecting,
    Ready,      // streaming preview, no operation in progress
    Enrolling,
    Identifying,
    Faulted,
}

/// <summary>Coarse guidance derived from <c>JXPalm_GetPalmHeight</c>.</summary>
public enum PalmPosition
{
    None,       // no palm in view
    TooClose,   // palm too near the sensor -> user should RAISE it
    TooFar,     // palm too far from the sensor -> user should LOWER it
    Good,       // inside the capture zone
}

/// <summary>Shared distance thresholds (mm) for guidance + the on-screen meter.</summary>
public static class PalmZone
{
    public const int DisplayMinMm = 40;   // bottom of the meter
    public const int DisplayMaxMm = 220;  // top of the meter
    public const int GoodMinMm = 65;      // capture zone, lower bound
    public const int GoodMaxMm = 150;     // capture zone, upper bound
    public const int NoPalmLowMm = 45;    // <= this -> sensor sees nothing (reports ~0)
    public const int NoPalmMm = 300;      // >= this -> treat as "no palm"

    public static double Fraction(int mm) =>
        Math.Clamp((mm - DisplayMinMm) / (double)(DisplayMaxMm - DisplayMinMm), 0d, 1d);

    public static double GoodBandBottomFraction => Fraction(GoodMinMm);
    public static double GoodBandTopFraction => Fraction(GoodMaxMm);
    public static double GoodBandHeightFraction => GoodBandTopFraction - GoodBandBottomFraction;

    public static PalmPosition Classify(int mm) => mm switch
    {
        <= NoPalmLowMm or >= NoPalmMm => PalmPosition.None,
        < GoodMinMm => PalmPosition.TooClose,
        > GoodMaxMm => PalmPosition.TooFar,
        _ => PalmPosition.Good,
    };
}

/// <summary>Live palm-tracking snapshot pushed to the UI every preview tick.</summary>
public sealed record PalmTracking(int DistanceMm, PalmPosition Position, double ZoneFraction)
{
    public bool InZone => Position == PalmPosition.Good;
}

/// <summary>One preview frame: 8-bit greyscale, <see cref="Interop.JXPalmNative.ImageWidth"/> x <see cref="Interop.JXPalmNative.ImageHeight"/>.</summary>
public sealed record PalmFrame(byte[] Gray8, int Width, int Height, PalmPosition Position, int DistanceMm);

public sealed record EnrollResult(bool Success, byte[]? Template, int Quality, string Message);

public sealed record IdentifyResult(bool Matched, int UserId, float Score, string Message);

public sealed record VerifyResult(bool Matched, float Score, string Message);

public sealed record DeviceOpenResult(bool Success, int DeviceIndex, string SdkVersion, string Message);
