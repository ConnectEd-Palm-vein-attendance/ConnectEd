using System.Security.Cryptography;

namespace ConnectEd.Palm.Data;

/// <summary>
/// Encrypts palm templates at rest with Windows DPAPI (per Windows user account).
/// No key material to manage; ciphertext is only decryptable by the same user on this machine.
/// For a multi-machine / shared deployment this is where a KMS-backed key would slot in instead.
/// </summary>
internal static class TemplateProtector
{
    private static readonly byte[] Entropy = "ConnectEd.Palm.v1"u8.ToArray();

    public static byte[] Protect(byte[] plaintext) =>
        ProtectedData.Protect(plaintext, Entropy, DataProtectionScope.CurrentUser);

    public static byte[] Unprotect(byte[] ciphertext) =>
        ProtectedData.Unprotect(ciphertext, Entropy, DataProtectionScope.CurrentUser);
}
