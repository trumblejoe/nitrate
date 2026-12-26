using System.Buffers.Binary;
using System.Runtime.InteropServices;

namespace Nitrate.Companion.Unwanted;

/// <summary>
/// How many names (hard links) a file has, from Linux's statx, whose answer is laid out the same on
/// every processor. A file still seeding from another folder has two or more.
/// </summary>
public static class HardLinks
{
    private const int CurrentFolder = -100;
    private const uint WantLinks = 0x4;
    private const int LinksAt = 16;

    /// <summary>The number of names [path] has; null where it can't be told (another system, or no such file).</summary>
    public static int? Count(string path)
    {
        if (!OperatingSystem.IsLinux())
        {
            return null;
        }

        try
        {
            var answer = new byte[256];
            return Statx(CurrentFolder, path, 0, WantLinks, answer) == 0 && (BinaryPrimitives.ReadUInt32LittleEndian(answer) & WantLinks) != 0
                ? (int)BinaryPrimitives.ReadUInt32LittleEndian(answer.AsSpan(LinksAt))
                : null;
        }
        catch (Exception e) when (e is DllNotFoundException or EntryPointNotFoundException)
        {
            return null;
        }
    }

    [DllImport("libc", EntryPoint = "statx")]
    private static extern int Statx(int folder, [MarshalAs(UnmanagedType.LPUTF8Str)] string path, int flags, uint mask, [Out] byte[] answer);
}
