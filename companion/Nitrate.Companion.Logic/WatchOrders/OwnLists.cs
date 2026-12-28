using System.Text;

namespace Nitrate.Companion.WatchOrders;

/// <summary>
/// Watch orders made on this server. Kept as list files like the others (in <c>nitrate-companion/watch-orders/own</c>),
/// so everything that works for those works for these: a copy for each user, breaks, Recommended, matching by
/// database id. A list's id is inside its file, given when it's made; what the file is called means nothing.
/// </summary>
public static class OwnLists
{
    /// <summary>An id for a new list.</summary>
    public static string NewId() => Guid.NewGuid().ToString("D");

    public static IReadOnlyList<WatchOrderList> Load(string? folder) => Files(folder).Select(f => f.List).ToList();

    /// <summary>The list's lines (without its name and description), or null if there's no such list.</summary>
    public static IReadOnlyList<string>? Lines(string folder, string id) =>
        PathFor(folder, id) is { } path
            ? File.ReadAllLines(path).Where(l => l.Trim().Length > 0 && !IsHeader(l)).ToList()
            : null;

    /// <summary>Checks the list and saves it.</summary>
    /// <exception cref="InvalidDataException">A line isn't understood, or there's nothing in it.</exception>
    public static async Task<WatchOrderList> SaveAsync(string folder, string id, string name, string? description, IEnumerable<string> lines, CancellationToken ct)
    {
        name = OneLine(name);
        description = OneLine(description ?? string.Empty);
        var path = PathFor(folder, id) ?? Path.Combine(folder, Guid.Parse(id).ToString("N") + ".txt");
        var text = new StringBuilder().Append(ListFile.IdLine).Append(' ').Append(id).Append("\nplaylist: ").Append(name).Append('\n');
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

        var list = ListFile.Parse(text.ToString()) with { Own = true };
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

    private static string? PathFor(string folder, string id) => Files(folder).Where(f => f.List.Id == id).Select(f => f.Path).FirstOrDefault();

    private static List<(string Path, WatchOrderList List)> Files(string? folder)
    {
        var lists = new List<(string, WatchOrderList)>();
        foreach (var file in folder is not null && Directory.Exists(folder) ? Directory.GetFiles(folder, "*.txt") : [])
        {
            try
            {
                var text = File.ReadAllText(file);
                var list = ListFile.Parse(text);
                if (list.Id.Length == 0)
                {
                    // Made with the old plugin, or put here by hand: it gets its id now, for good.
                    list = list with { Id = NewId() };
                    File.WriteAllText(file, $"{ListFile.IdLine} {list.Id}\n{text}");
                }

                lists.Add((file, list with { Own = true }));
            }
            catch (Exception ex) when (ex is IOException or InvalidDataException or UnauthorizedAccessException)
            {
                // One that can't be read is left alone; its playlists stay as they are.
            }
        }

        return lists;
    }

    private static bool IsHeader(string line)
    {
        line = line.TrimStart();
        return line.StartsWith('#')
            || new[] { "playlist:", "description:", "updates:", "upcoming:", "breaks:" }.Any(h => line.StartsWith(h, StringComparison.OrdinalIgnoreCase));
    }

    private static string OneLine(string s) => string.Join(' ', s.Split((char[]?)null, StringSplitOptions.RemoveEmptyEntries));
}
