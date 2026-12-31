using System.Buffers.Binary;
using System.Security.Cryptography;
using System.Text;

namespace Raven.Companion.Offsite;

/// <summary>What a passphrase comes to: the key it gives with [Salt]. Kept on the server in the passphrase's place, which can't be worked out from it.</summary>
public sealed record SealKey(byte[] Salt, int Rounds, byte[] Key)
{
    /// <summary>PBKDF2-SHA256 rounds for a new key (OWASP's figure).</summary>
    public const int DefaultRounds = 600_000;

    /// <summary>A new key from [passphrase].</summary>
    public static SealKey New(string passphrase, int rounds = DefaultRounds) => From(passphrase, RandomNumberGenerator.GetBytes(16), rounds);

    /// <summary>The key [passphrase] gives with [salt].</summary>
    public static SealKey From(string passphrase, byte[] salt, int rounds) =>
        new(salt, rounds, Rfc2898DeriveBytes.Pbkdf2(Encoding.UTF8.GetBytes(passphrase.Normalize(NormalizationForm.FormC)), salt, rounds, HashAlgorithmName.SHA256, 32));
}

/// <summary>
/// An encrypted file: AES-256-GCM in pieces of 1 MB, each numbered and the last marked, so nothing can be
/// changed, reordered or cut off unnoticed. Its start: "RAVENBK1", the passphrase's rounds (4 bytes, big
/// endian) and salt (16), and the file's own salt (16). The file's key is HKDF-SHA256 of the passphrase's
/// key with that salt and the whole start as its info. A piece's nonce: 7 zeros, its number (4 bytes, big
/// endian), then 1 for the last piece, else 0; its 16-byte tag follows it.
/// </summary>
public static class SealedFile
{
    private const int Piece = 1 << 20;
    private const int Tag = 16;
    private const int Start = 44;
    private const int MostRounds = 10_000_000;

    private static ReadOnlySpan<byte> Magic => "RAVENBK1"u8;

    /// <summary>Encrypts [from] into [to].</summary>
    public static void Seal(Stream from, Stream to, SealKey key, CancellationToken cancellationToken = default)
    {
        var start = new byte[Start];
        Magic.CopyTo(start);
        BinaryPrimitives.WriteInt32BigEndian(start.AsSpan(8), key.Rounds);
        key.Salt.CopyTo(start, 12);
        RandomNumberGenerator.Fill(start.AsSpan(28));
        to.Write(start);
        using var aes = Cipher(key, start);
        Pieces(from, Piece, cancellationToken, (piece, nonce) =>
        {
            var sealedPiece = new byte[piece.Length + Tag];
            aes.Encrypt(nonce, piece, sealedPiece.AsSpan(0, piece.Length), sealedPiece.AsSpan(piece.Length));
            to.Write(sealedPiece);
        });
    }

    /// <summary>Decrypts [from] into [to]; a <see cref="SaidException"/> when the passphrase isn't the file's, or it's damaged. What was written by then isn't to be used.</summary>
    public static void Open(Stream from, Stream to, string passphrase, CancellationToken cancellationToken = default)
    {
        var start = new byte[Start];
        if (from.ReadAtLeast(start, Start, throwOnEndOfStream: false) < Start || !start.AsSpan(0, 8).SequenceEqual(Magic)
            || BinaryPrimitives.ReadInt32BigEndian(start.AsSpan(8)) is not (> 0 and <= MostRounds))
        {
            throw Damaged();
        }

        var rounds = BinaryPrimitives.ReadInt32BigEndian(start.AsSpan(8));
        using var aes = Cipher(SealKey.From(passphrase, start[12..28], rounds), start);
        var first = true;
        Pieces(from, Piece + Tag, cancellationToken, (piece, nonce) =>
        {
            if (piece.Length < Tag)
            {
                throw Damaged();
            }

            var plain = new byte[piece.Length - Tag];
            try
            {
                aes.Decrypt(nonce, piece.AsSpan(0, plain.Length), piece.AsSpan(plain.Length), plain);
            }
            catch (AuthenticationTagMismatchException)
            {
                throw first ? new SaidException(Said.It("offsite_wrong_passphrase", "The passphrase does not match this backup.")) : Damaged();
            }

            first = false;
            to.Write(plain);
        });
    }

    private static SaidException Damaged() => new(Said.It("offsite_damaged", "This backup is damaged or incomplete. Choose another one."));

    private static AesGcm Cipher(SealKey key, byte[] start) => new(HKDF.DeriveKey(HashAlgorithmName.SHA256, key.Key, 32, start[28..], start), Tag);

    /// <summary>[from] in pieces of [size], the last (perhaps empty) known to be it.</summary>
    private static void Pieces(Stream from, int size, CancellationToken cancellationToken, Action<byte[], byte[]> each)
    {
        var piece = Next();
        for (var number = 0; ; number = checked(number + 1))
        {
            cancellationToken.ThrowIfCancellationRequested();
            var next = piece.Length == size ? Next() : [];
            var nonce = new byte[12];
            BinaryPrimitives.WriteInt32BigEndian(nonce.AsSpan(7), number);
            nonce[11] = next.Length == 0 ? (byte)1 : (byte)0;
            each(piece, nonce);
            if (next.Length == 0)
            {
                return;
            }

            piece = next;
        }

        byte[] Next()
        {
            var buffer = new byte[size];
            var read = from.ReadAtLeast(buffer, size, throwOnEndOfStream: false);
            return read == size ? buffer : buffer[..read];
        }
    }
}
