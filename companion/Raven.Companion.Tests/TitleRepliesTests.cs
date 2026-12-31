using Jellyfin.Data.Enums;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Entities.Movies;
using MediaBrowser.Controller.Entities.TV;
using MediaBrowser.Controller.Library;
using Raven.Companion.Replies;
using Raven.Companion.Storage;
using Xunit;

namespace Raven.Companion.Tests;

public class TitleRepliesTests
{
    private static IReadOnlyList<string> Emojis(string overview, string[]? tags = null, string[]? genres = null, bool episode = false) =>
        ReplyRules.Emojis(new TitleWords(overview, tags ?? [], genres ?? []), episode);

    [Theory]
    [InlineData("Katniss Everdeen", "Katniss")]
    [InlineData("Dr. Gregory House", "Gregory")]
    [InlineData("Peeta Mellark / Young Peeta", "Peeta")]
    [InlineData("Theodore 'Ted' Lasso", "Ted")]
    [InlineData("The Doctor", "The Doctor")]
    [InlineData("Woody (voice)", "Woody")]
    [InlineData("Herself", null)]
    [InlineData("Narrator (voice)", null)]
    [InlineData("Guard #2", null)]
    [InlineData("Soldier (uncredited)", null)]
    [InlineData("   ", null)]
    public void RolesReadAsPeopleWouldCallThem(string role, string? name) => Assert.Equal(name, ReplyRules.CharacterName(role));

    [Fact]
    public void NamesComeFromTheMainCast()
    {
        Credited[] cast =
        [
            new("Ada", "Actor", "Kestrel Everwood"), new("Ben", "Actor", "Dr. Pell Marsh (voice)"), new("Cal", "Actor", "Himself"), new("Dee", "Actor", string.Empty),
            new("Guest", "GuestStar", "Odo Finch"), new("Fay", "Director", "Director"), new("Eve", "Actor", "Theodore \"Teddy\" Gale"), new("Gus", "Actor", "Rue Pell"),
        ];
        Assert.Equal(["Kestrel", "Pell", "Teddy"], ReplyRules.Names(cast));
    }

    [Fact]
    public void EmojisComeFromTagsThenTheOverviewThenGenres()
    {
        // archery (tag), death and competition (overview, in that order), then science fiction and adventure (genres).
        string[] tags = ["archery", "dystopia"], genres = ["Science Fiction", "Adventure"];
        Assert.Equal(["🏹", "💀", "🏆", "🚀", "🗺️"], Emojis("A girl must fight to the death in a televised competition.", tags, genres));
        // An episode's overview leads, and doesn't give a death away.
        Assert.Equal(["🏆", "🏹", "🚀", "🗺️"], Emojis("A girl must fight to the death in a televised competition.", tags, genres, episode: true));
        Assert.Equal(["💍"], Emojis("Two houses meet at a wedding; a killer waits.", episode: true));
    }

    [Fact]
    public void WordsMatchWholeAndInThePlural()
    {
        Assert.Equal(["🧟", "🦈"], Emojis("Zombies overrun a ship far out at sea."));
        Assert.Equal(["🍳", "💍"], Emojis("A chef caters her sister's wedding."));
        // "scatter" holds "cat" but isn't one; "action" in an overview isn't the genre.
        Assert.Empty(Emojis("They scatter into action."));
        Assert.Equal(["💥"], Emojis(string.Empty, genres: ["Action"]));
        Assert.Equal(ReplyRules.MaxEmojis, Emojis("A wizard, a dragon, a pirate, a robot, a vampire, a spy, a spider, a dog and a baby walk into a bar.").Count);
        foreach (var entry in ReplyRules.Table)
        {
            foreach (var word in entry.Words)
            {
                Assert.Equal(2, new ReplyRules.Entry("x", [word]).FirstIn(["one", "two", .. (word + "s").Split(' '), "end"]));
                Assert.Equal(-1, new ReplyRules.Entry("x", [word]).FirstIn(word.Split(' ')[..^1].ToList()));
            }
        }
    }

    [Fact]
    public void KindsAreTheMostTellingFirst() =>
        Assert.Equal(["horror", "scifi", "drama"], ReplyRules.Kinds(new TitleWords(null, ["Haunted"], ["Drama", "Science Fiction"])));

    /// <summary>The whole library once, then only what's changed; asking never works anything out.</summary>
    [Fact]
    public void KeepsWhatATitlesRepliesAre()
    {
        var show = new Series { Id = Guid.NewGuid(), Overview = "A dragon wakes.", Genres = ["Fantasy"] };
        var wedding = new Episode { Id = Guid.NewGuid(), SeriesId = show.Id, Overview = "A wedding." };
        var film = new Movie { Id = Guid.NewGuid(), Overview = "A pirate sails." };
        var items = new BaseItem[] { show, wedding }.ToDictionary(i => i.Id);
        DateTime? since = null;
        var people = 0;
        var library = SmartCollectionTriggerTests.Fake.Of<ILibraryManager>(f =>
        {
            f.Answers["GetItemIds"] = a => { since = ((InternalItemsQuery)a![0]!).MinDateLastSaved; return (IReadOnlyList<Guid>)(since is null ? items.Keys.ToList() : []); };
            f.Answers["GetItemById"] = a => items.GetValueOrDefault((Guid)a![0]!);
            f.Answers["GetPeople"] = _ => { people++; return (IReadOnlyList<PersonInfo>)[new PersonInfo { Name = "Ann", Role = "Mira Vale", Type = PersonKind.Actor }]; };
        });
        var db = new CompanionDb(":memory:");
        var replies = new TitleReplies(db, library, TimeProvider.System);

        Assert.Equal(2, replies.Look(CancellationToken.None));
        Assert.Equal(1, people);
        var kept = replies.Of(wedding)!;
        Assert.Equal(["Mira"], kept.Names);
        Assert.Equal(["💍", "🐉"], kept.Emojis);
        Assert.Equal(["scifi"], kept.Kinds);

        // Started again: only what was saved since.
        Assert.Equal(0, new TitleReplies(db, library, TimeProvider.System).Look(CancellationToken.None));
        Assert.NotNull(since);

        // A new title: nothing yet when asked, made at the next go.
        items[film.Id] = film;
        Assert.Null(replies.Of(film));
        Assert.Equal(1, people);
        Assert.Equal(1, replies.MakeDue(CancellationToken.None));
        Assert.Equal("🏴‍☠️", replies.Of(film)!.Emojis[0]);
        Assert.Equal(0, replies.MakeDue(CancellationToken.None));

        // Its details change.
        film.Overview = "A robot sails.";
        replies.Due(film);
        replies.MakeDue(CancellationToken.None);
        Assert.Equal("🤖", replies.Of(film)!.Emojis[0]);
        replies.Forget(film.Id);
        Assert.Null(replies.Of(film));
    }
}
