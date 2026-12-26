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
    private const uint WantOwner = 0x18;
    private const int UserAt = 20;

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

    /// <summary>
    /// Gives [to] the owner, group and permissions of [from], as far as the server is allowed, so
    /// whatever else manages the library can still change the file. False when it could not: the owner
    /// differs, and the file isn't one anybody may write to.
    /// </summary>
    public static bool OwnAs(string from, string to)
    {
        if (!OperatingSystem.IsLinux())
        {
            return true;
        }

        var (was, now) = (Owner(from), Owner(to));
        if (was != now && Chown(to, was.User, was.Group) != 0)
        {
            // Not allowed to give a file away: the group alone may be.
            _ = Chown(to, uint.MaxValue, was.Group);
        }

        File.SetUnixFileMode(to, File.GetUnixFileMode(from));
        return (File.GetUnixFileMode(to) == File.GetUnixFileMode(from)) && (Owner(to) == was || File.GetUnixFileMode(to).HasFlag(UnixFileMode.OtherWrite));
    }

    private static (uint User, uint Group) Owner(string path)
    {
        var answer = new byte[256];
        return Statx(CurrentFolder, path, 0, WantOwner, answer) == 0
            ? (BinaryPrimitives.ReadUInt32LittleEndian(answer.AsSpan(UserAt)), BinaryPrimitives.ReadUInt32LittleEndian(answer.AsSpan(UserAt + 4)))
            : throw new IOException("the file's owner could not be read"); // English on purpose: an internal fault.
    }

    /// <summary>Gives [file] a second name; false where the storage can't.</summary>
    public static bool Make(string file, string name) => OperatingSystem.IsLinux() && Link(file, name) == 0;

    [DllImport("libc", EntryPoint = "link")]
    private static extern int Link([MarshalAs(UnmanagedType.LPUTF8Str)] string file, [MarshalAs(UnmanagedType.LPUTF8Str)] string name);

    [DllImport("libc", EntryPoint = "chown")]
    private static extern int Chown([MarshalAs(UnmanagedType.LPUTF8Str)] string path, uint user, uint group);

    [DllImport("libc", EntryPoint = "statx")]
    private static extern int Statx(int folder, [MarshalAs(UnmanagedType.LPUTF8Str)] string path, int flags, uint mask, [Out] byte[] answer);
}
