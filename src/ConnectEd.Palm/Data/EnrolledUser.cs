namespace ConnectEd.Palm.Data;

public sealed class EnrolledUser
{
    public int UserId { get; init; }
    public string Name { get; set; } = "";
    public string AlgoVersion { get; init; } = "";
    public DateTime CreatedUtc { get; init; }

    /// <summary>Decrypted 10 KB registration template. Not persisted in the clear.</summary>
    public byte[] Template { get; init; } = Array.Empty<byte>();

    public string CreatedLocal => CreatedUtc.ToLocalTime().ToString("yyyy-MM-dd HH:mm");
}
