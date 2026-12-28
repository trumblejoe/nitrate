using System.Text;

namespace Nitrate.Companion.WatchOrders;

/// <summary>
/// Watch orders made on this server. Kept as list files like the others
/// (<c>nitrate-companion/watch-orders/own/3f2a….txt</c>), so everything that works for those
/// works for these: a copy for each user, breaks, Recommended, matching by database id. A list's id is
/// "own." and its file's name, given when it's made and kept whatever it's called later.
/// </summary>
public static class OwnLists
{
    /// <summary>Begins every id: no list from the repository has a dot in its own.</summary>
    private const string Prefix = "own.";

    /// <summary>An id for a new list.</summary>
    public static string NewId() => Prefix + Guid.NewGuid().ToString("N");

    public static IReadOnlyList<WatchOrderList> Load(string? folder)
    {
        if (folder is null || !Directory.Exists(folder))
        {
            return [];
        }

        var lists = new List<WatchOrderList>();
        foreach (var file in Directory.EnumerateFiles(folder, "*.txt"))
        {
            try
            {
                lists.Add(ListFile.Parse(File.ReadAllText(file)) with { Own = true, Id = Prefix + Path.GetFileNameWithoutExtension(file) });
            }
            catch (Exception ex) when (ex is IOException or InvalidDataException or UnauthorizedAccessException)
            {
                // One that can't be read is left alone; its playlists stay as they are.
            }
        }

        return lists;
    }

    /// <summary>The list's lines (without its name and description), or null if there's no such list.</summary>
    public static IReadOnlyList<string>? Lines(string folder, string id) =>
        PathFor(folder, id) is { } path && File.Exists(path)
            ? File.ReadAllLines(path).Where(l => l.Trim().Length > 0 && !IsHeader(l)).ToList()
            : null;

    /// <summary>Checks the list and saves it.</summary>
    /// <exception cref="InvalidDataException">A line isn't understood, or there's nothing in it.</exception>
    public static async Task<WatchOrderList> SaveAsync(string folder, string id, string name, string? description, IEnumerable<string> lines, CancellationToken ct)
    {
        name = OneLine(name);
        description = OneLine(description ?? string.Empty);
        var path = PathFor(folder, id) ?? throw new InvalidDataException("Not the id of a list made here.");
        var text = new StringBuilder().Append("playlist: ").Append(name).Append('\n');
        if (description.Length > 0)
        {
            text.Append("description: ").Append(description).Append('\n');
        }

        foreach (var line in lines.Select(OneLine).Where(l => l.Length > 0))
        {
            if (IsHeader(line))
            {
                throw new InvalidDataException("Only shows, episodes, movies and breaks can be in a list.");
            }

            text.Append(line).Append('\n');
        }

        var list = ListFile.Parse(text.ToString()) with { Own = true, Id = id };
        if (list.Entries.Count == 0)
        {
            throw new InvalidDataException("Add at least one movie or episode.");
        }

        Directory.CreateDirectory(folder);
        var temp = path + ".tmp";
        await File.WriteAllTextAsync(temp, text.ToString(), ct).ConfigureAwait(false);
        File.Move(temp, path, overwrite: true);
        return list;
    }

    public static void Delete(string folder, string id)
    {
        if (PathFor(folder, id) is { } path)
        {
            File.Delete(path);
        }
    }

    /// <summary>The file of the list [id]: letters, digits and dashes only, so it can't leave the folder.</summary>
    private static string? PathFor(string folder, string id) =>
        id.StartsWith(Prefix, StringComparison.Ordinal) && id[Prefix.Length..] is { Length: > 0 and <= 100 } key && key.All(c => char.IsAsciiLetterOrDigit(c) || c == '-')
            ? Path.Combine(folder, key + ".txt") : null;

    private static bool IsHeader(string line)
    {
        line = line.TrimStart();
        return line.StartsWith('#')
            || new[] { "playlist:", "description:", "updates:", "upcoming:", "breaks:" }.Any(h => line.StartsWith(h, StringComparison.OrdinalIgnoreCase));
    }

    private static string OneLine(string s) => string.Join(' ', s.Split((char[]?)null, StringSplitOptions.RemoveEmptyEntries));
}
