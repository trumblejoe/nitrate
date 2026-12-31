using System.Globalization;
using System.Net;
using System.Net.Http.Headers;
using System.Net.Http.Json;
using System.Text.Json;
using System.Text.RegularExpressions;

namespace Raven.Companion.Offsite;

/// <summary>A backup on GitHub.</summary>
public record OffsiteFile(long Id, string Name, long At, long Bytes);

/// <summary>The private repository backups are kept in, and the token for it.</summary>
public record GitHubPlace(string Repository, string Token);

/// <summary>
/// The backups as files of one GitHub release ("raven-backup") of a private repository, never commits,
/// whose history would keep every one of them. A public repository is refused, each time.
/// </summary>
public partial class GitHubShelf
{
    private const string Release = "raven-backup";
    private const string Stamp = "yyyyMMdd-HHmmss";
    private readonly HttpClient _http;

    /// <summary>Initializes a new instance of the <see cref="GitHubShelf"/> class.</summary>
    public GitHubShelf(HttpClient http) => _http = http;

    /// <summary>"owner/name" from that or the repository's address; a <see cref="SaidException"/> for anything else.</summary>
    public static string Repository(string typed)
    {
        var name = typed.Trim().TrimEnd('/');
        name = Address().Replace(name, string.Empty);
        name = name.EndsWith(".git", StringComparison.OrdinalIgnoreCase) ? name[..^4] : name;
        return Name().IsMatch(name) && name.Split('/')[1] is not ("." or "..") ? name
            : throw new SaidException(Said.It("offsite_repository_name", "Enter the repository as owner/name."));
    }

    /// <summary>What a backup made at [at] is called.</summary>
    public static string NameAt(DateTimeOffset at) => "raven-" + at.UtcDateTime.ToString(Stamp, CultureInfo.InvariantCulture) + ".rvnbak";

    /// <summary>The release backups go in, made if it isn't there: with it, the token is known to be allowed to write.</summary>
    public async Task<long> Ready(GitHubPlace place, CancellationToken cancellationToken)
    {
        await Private(place, cancellationToken).ConfigureAwait(false);
        if (await Find(place, cancellationToken).ConfigureAwait(false) is { } there)
        {
            return there;
        }

        var made = await Make(place, cancellationToken).ConfigureAwait(false);
        if (made is null)
        {
            // An empty repository can't have a release: its first file.
            var readme = Convert.ToBase64String("# Raven backups\n\nEncrypted backups made by Raven Companion. They are attached to this repository's release and can be opened only with their passphrase.\n"u8); // English on purpose: a file for GitHub
            using var put = await Send(HttpMethod.Put, place, "contents/README.md", cancellationToken, JsonContent.Create(new { message = "Raven backups", content = readme })).ConfigureAwait(false);
            await Check(put, cancellationToken, writing: true).ConfigureAwait(false);
            made = await Make(place, cancellationToken).ConfigureAwait(false);
        }

        return made ?? throw Odd(422);
    }

    /// <summary>The backups there, newest first.</summary>
    public async Task<IReadOnlyList<OffsiteFile>> List(GitHubPlace place, CancellationToken cancellationToken)
    {
        await Private(place, cancellationToken).ConfigureAwait(false);
        return await Find(place, cancellationToken).ConfigureAwait(false) is { } release
            ? (await Assets(place, release, cancellationToken).ConfigureAwait(false)).Where(a => a.Whole).Select(a => a.File).ToList()
            : [];
    }

    /// <summary>Puts [content] there as [name], and gives it back only when GitHub has all of it.</summary>
    public async Task<OffsiteFile> Put(GitHubPlace place, long release, string name, Stream content, CancellationToken cancellationToken)
    {
        // What an upload that was cut off left.
        foreach (var cut in (await Assets(place, release, cancellationToken).ConfigureAwait(false)).Where(a => !a.Whole))
        {
            await Delete(place, cut.File.Id, cancellationToken).ConfigureAwait(false);
        }

        var length = content.Length;
        using var body = new StreamContent(content);
        body.Headers.ContentType = new MediaTypeHeaderValue("application/octet-stream");
        body.Headers.ContentLength = length;
        using var answer = await Send(HttpMethod.Post, place, $"releases/{release}/assets?name={Uri.EscapeDataString(name)}", cancellationToken, body, "uploads.github.com").ConfigureAwait(false);
        await Check(answer, cancellationToken, writing: true).ConfigureAwait(false);
        return (await Assets(place, release, cancellationToken).ConfigureAwait(false)).FirstOrDefault(a => a.Whole && a.File.Name == name && a.File.Bytes == length)?.File
            ?? throw new SaidException(Said.It("offsite_not_whole", "GitHub did not receive the whole backup."));
    }

    /// <summary>Deletes a backup.</summary>
    public async Task Delete(GitHubPlace place, long file, CancellationToken cancellationToken)
    {
        using var answer = await Send(HttpMethod.Delete, place, $"releases/assets/{file}", cancellationToken).ConfigureAwait(false);
        if (answer.StatusCode != HttpStatusCode.NotFound)
        {
            await Check(answer, cancellationToken, writing: true).ConfigureAwait(false);
        }
    }

    /// <summary>Downloads a backup into [to].</summary>
    public async Task Get(GitHubPlace place, long file, Stream to, CancellationToken cancellationToken)
    {
        // Sent on to GitHub's storage, without the token (HttpClient drops it).
        using var answer = await Send(HttpMethod.Get, place, $"releases/assets/{file}", cancellationToken, accept: "application/octet-stream").ConfigureAwait(false);
        await Check(answer, cancellationToken).ConfigureAwait(false);
        try
        {
            // The client's own limit ends with the answer's head.
            using var limit = CancellationTokenSource.CreateLinkedTokenSource(cancellationToken);
            limit.CancelAfter(TimeSpan.FromHours(1));
            await answer.Content.CopyToAsync(to, limit.Token).ConfigureAwait(false);
        }
        catch (Exception e) when (e is HttpRequestException or IOException || (e is OperationCanceledException && !cancellationToken.IsCancellationRequested))
        {
            throw Unreachable();
        }
    }

    [GeneratedRegex("^(https?://)?(www\\.)?github\\.com/", RegexOptions.IgnoreCase)]
    private static partial Regex Address();

    [GeneratedRegex("^[A-Za-z0-9-]{1,39}/[A-Za-z0-9._-]{1,100}$")]
    private static partial Regex Name();

    [GeneratedRegex("^raven-(\\d{8}-\\d{6})\\.rvnbak$")]
    private static partial Regex Backup();

    private static SaidException Unreachable() => new(Said.It("offsite_unreachable", "GitHub could not be reached from the server."));

    private static SaidException Odd(int status) => new(Said.It("offsite_github_error", $"GitHub answered with an error ({status}).", status));

    private async Task Private(GitHubPlace place, CancellationToken cancellationToken)
    {
        using var answer = await Send(HttpMethod.Get, place, string.Empty, cancellationToken).ConfigureAwait(false);
        await Check(answer, cancellationToken).ConfigureAwait(false);
        var repository = await Read(answer, cancellationToken).ConfigureAwait(false);
        if (!repository.TryGetProperty("private", out var hidden) || hidden.ValueKind != JsonValueKind.True)
        {
            throw new SaidException(Said.It("offsite_public", "This repository is public. Backups are kept only in a private one."));
        }
    }

    private async Task<long?> Find(GitHubPlace place, CancellationToken cancellationToken)
    {
        using var answer = await Send(HttpMethod.Get, place, "releases/tags/" + Release, cancellationToken).ConfigureAwait(false);
        if (answer.StatusCode == HttpStatusCode.NotFound)
        {
            return null;
        }

        await Check(answer, cancellationToken).ConfigureAwait(false);
        return (await Read(answer, cancellationToken).ConfigureAwait(false)).GetProperty("id").GetInt64();
    }

    /// <summary>Makes the release; null when GitHub says it can't be made there (422).</summary>
    private async Task<long?> Make(GitHubPlace place, CancellationToken cancellationToken)
    {
        var release = new { tag_name = Release, name = "Raven backups", body = "Encrypted backups made by Raven Companion." }; // English on purpose: a file for GitHub
        using var answer = await Send(HttpMethod.Post, place, "releases", cancellationToken, JsonContent.Create(release)).ConfigureAwait(false);
        if (answer.StatusCode is HttpStatusCode.UnprocessableEntity or HttpStatusCode.Conflict)
        {
            return null;
        }

        await Check(answer, cancellationToken, writing: true).ConfigureAwait(false);
        return (await Read(answer, cancellationToken).ConfigureAwait(false)).GetProperty("id").GetInt64();
    }

    /// <summary>The release's files that are ours, newest first; not whole: an upload cut off.</summary>
    private async Task<List<Asset>> Assets(GitHubPlace place, long release, CancellationToken cancellationToken)
    {
        using var answer = await Send(HttpMethod.Get, place, $"releases/{release}/assets?per_page=100", cancellationToken).ConfigureAwait(false);
        await Check(answer, cancellationToken).ConfigureAwait(false);
        return (await Read(answer, cancellationToken).ConfigureAwait(false)).EnumerateArray()
            .Select(a => (Asset: a, Name: a.GetProperty("name").GetString() ?? string.Empty))
            .Where(a => Backup().IsMatch(a.Name))
            .Select(a => new Asset(
                new OffsiteFile(
                    a.Asset.GetProperty("id").GetInt64(), a.Name,
                    DateTimeOffset.TryParseExact(Backup().Match(a.Name).Groups[1].Value, Stamp, CultureInfo.InvariantCulture, DateTimeStyles.AssumeUniversal, out var at) ? at.ToUnixTimeMilliseconds() : 0,
                    a.Asset.GetProperty("size").GetInt64()),
                a.Asset.TryGetProperty("state", out var state) && state.GetString() == "uploaded"))
            .OrderByDescending(a => a.File.At).ToList();
    }

    private async Task<HttpResponseMessage> Send(HttpMethod method, GitHubPlace place, string path, CancellationToken cancellationToken, HttpContent? body = null, string host = "api.github.com", string accept = "application/vnd.github+json")
    {
        using var ask = new HttpRequestMessage(method, new Uri($"https://{host}/repos/{place.Repository}{(path.Length > 0 ? "/" : string.Empty)}{path}")) { Content = body };
        ask.Headers.Authorization = new AuthenticationHeaderValue("Bearer", place.Token);
        ask.Headers.UserAgent.ParseAdd("Raven-Companion");
        ask.Headers.Accept.ParseAdd(accept);
        ask.Headers.Add("X-GitHub-Api-Version", "2022-11-28");
        try
        {
            return await _http.SendAsync(ask, HttpCompletionOption.ResponseHeadersRead, cancellationToken).ConfigureAwait(false);
        }
        catch (Exception e) when (e is HttpRequestException or IOException || (e is OperationCanceledException && !cancellationToken.IsCancellationRequested))
        {
            throw Unreachable();
        }
    }

    private static async Task Check(HttpResponseMessage answer, CancellationToken cancellationToken, bool writing = false)
    {
        if (answer.IsSuccessStatusCode)
        {
            return;
        }

        await answer.Content.LoadIntoBufferAsync(1 << 20, cancellationToken).ConfigureAwait(false);
        var limited = answer.Headers.TryGetValues("x-ratelimit-remaining", out var left) && left.FirstOrDefault() == "0";
        throw answer.StatusCode switch
        {
            HttpStatusCode.Unauthorized => new SaidException(Said.It("offsite_token", "GitHub did not accept the token. It may be mistyped or expired.")),
            HttpStatusCode.Forbidden or HttpStatusCode.NotFound when writing && !limited =>
                new SaidException(Said.It("offsite_no_write", "The token may not write to this repository. Give it the Contents permission, set to Read and write.")),
            HttpStatusCode.NotFound => new SaidException(Said.It("offsite_not_found", "GitHub has no such repository, or the token has no access to it.")),
            _ => Odd((int)answer.StatusCode),
        };
    }

    private static async Task<JsonElement> Read(HttpResponseMessage answer, CancellationToken cancellationToken)
    {
        try
        {
            return await answer.Content.ReadFromJsonAsync<JsonElement>(cancellationToken).ConfigureAwait(false);
        }
        catch (Exception e) when (e is HttpRequestException or IOException)
        {
            throw Unreachable();
        }
        catch (JsonException)
        {
            throw Odd((int)answer.StatusCode);
        }
    }

    private sealed record Asset(OffsiteFile File, bool Whole);
}
