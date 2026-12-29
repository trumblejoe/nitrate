using Raven.Companion.WatchOrders;
using MediaBrowser.Controller.Entities;
using Xunit;
using MediaBrowser.Controller.Entities.Movies;
using MediaBrowser.Controller.Entities.TV;
using MediaBrowser.Model.Entities;

namespace Raven.Companion.Tests.WatchOrders;

// A fake library. Titles and ids are made up.
public class DatabaseIdTests
{
    private const string Ids = """
        {
          "shows": {
            "Show A (2005)": { "tmdb": 11, "imdb": "tt0000011", "tvdb": 111 },
            "Show A (2023)": { "tvdb": 222, "raven": "tv-0a1b2c3d" },
            "Marvel's Show B (2015)": { "tmdb": 33 }
          },
          "movies": {}
        }
        """;

    private static T With<T>(T item, params (MetadataProvider Provider, string Id)[] ids)
        where T : BaseItem
    {
        item.Id = Guid.NewGuid();
        foreach (var (provider, id) in ids)
        {
            item.SetProviderId(provider, id);
        }

        return item;
    }

    private static Episode Ep(Series s, int season = 1) =>
        new() { Id = Guid.NewGuid(), SeriesId = s.Id, ParentIndexNumber = season, IndexNumber = 1, Name = "x" };

    private static LibraryMatcher Matcher(IEnumerable<Series> shows, IEnumerable<Episode> episodes, IEnumerable<Movie> movies, string aliases = "") =>
        new(shows, episodes, movies, aliases, IdStore.Parse(Ids));

    private static WatchOrderEntry Movie(DatabaseIds? ids) => new(null, null, null, "Some Movie", 2001, Ids: ids);

    [Fact]
    public void Movie_lines_carry_ids_next_to_alternate_titles()
    {
        var list = ListFile.Parse("playlist: X\nmovie: Some Movie (2001) | Other | tmdb:12 | imdb:tt0000034\nmovie: Plain (2002)");

        Assert.Equal(new DatabaseIds(12, "tt0000034"), list.Entries[0].Ids);
        Assert.Equal(["Other"], list.Entries[0].MovieAltTitles!);
        Assert.Null(list.Entries[1].Ids);
        Assert.Null(list.Entries[1].MovieAltTitles);
    }

    [Theory]
    [InlineData(MetadataProvider.Tmdb, "12")]
    [InlineData(MetadataProvider.Imdb, "tt0000034")]
    public void A_movie_matches_by_any_of_its_ids_whatever_it_is_called(MetadataProvider provider, string id)
    {
        var movie = With(new Movie { Name = "Ein Film", ProductionYear = 1990 }, (provider, id));

        Assert.Equal(movie.Id, Matcher([], [], [movie]).Match(Movie(new DatabaseIds(12, "tt0000034"))));
    }

    [Fact]
    public void A_movie_with_the_same_title_but_another_id_never_matches()
    {
        var other = With(new Movie { Name = "Some Movie", ProductionYear = 2001 }, (MetadataProvider.Tmdb, "99"));

        Assert.Null(Matcher([], [], [other]).Match(Movie(new DatabaseIds(12, "tt0000034"))));
        Assert.Equal(other.Id, Matcher([], [], [other]).Match(Movie(null))); // no id to go by: the title decides
    }

    /// <summary>The lists are published apart from the plugin, and those out now have the database's first name.</summary>
    [Fact]
    public void Ids_are_read_under_the_databases_first_name_too()
    {
        Assert.Equal(new DatabaseIds(Raven: "mv-0a1b2c3d"), ListFile.Parse("playlist: X\nmovie: Some Movie (2001) | nitrate:mv-0a1b2c3d").Entries[0].Ids);
        var ids = IdStore.Parse("""{"shows": {"Show A (2001)": {"tvdb": 5, "nitrate": "tv-0a1b2c3d"}, "Show B (2002)": {"raven": "tv-00000001"}}}""");
        Assert.Equal(new DatabaseIds(Tvdb: 5, Raven: "tv-0a1b2c3d"), ids.Show("Show A", 2001, null));
        Assert.Equal("tv-00000001", ids.Show("Show B", 2002, null)?.Raven);
    }

    [Fact]
    public void Raven_ids_match_shows_and_movies()
    {
        var list = ListFile.Parse("playlist: X\nmovie: Some Movie (2001) | Other | raven:mv-0a1b2c3d");
        Assert.Equal(new DatabaseIds(Raven: "mv-0a1b2c3d"), list.Entries[0].Ids);
        Assert.Equal(["Other"], list.Entries[0].MovieAltTitles!);

        var movie = With(new Movie { Name = "Ein Film", ProductionYear = 1990 });
        movie.SetProviderId("RavenDb", "mv-0a1b2c3d");
        var other = With(new Movie { Name = "Some Movie", ProductionYear = 2001 });
        other.SetProviderId("RavenDb", "mv-99999999");
        Assert.Equal(movie.Id, Matcher([], [], [other, movie]).Match(list.Entries[0]));
        Assert.Null(Matcher([], [], [other]).Match(list.Entries[0]));

        var show = With(new Series { Name = "Eine Serie" });
        show.SetProviderId("RavenDb", "tv-0a1b2c3d");
        var episode = Ep(show);
        Assert.Equal(episode.Id, Matcher([show], [episode], []).Match(new("Show A", 1, 1, null, 2023, SeriesYear: 2023)));
    }

    [Fact]
    public void A_Raven_id_beats_the_other_ids()
    {
        var otherShow = With(new Series { Name = "Show A", ProductionYear = 2023 }, (MetadataProvider.Tvdb, "222"));
        var show = With(new Series { Name = "Show A", ProductionYear = 2023 });
        show.SetProviderId("RavenDb", "tv-0a1b2c3d");
        var episode = Ep(show);
        WatchOrderEntry entry = new("Show A", 1, 1, null, 2023, SeriesYear: 2023);
        Assert.Equal(episode.Id, Matcher([otherShow, show], [Ep(otherShow), episode], []).Match(entry));

        var otherMovie = With(new Movie { Name = "Some Movie", ProductionYear = 2001 }, (MetadataProvider.Tmdb, "12"));
        var movie = With(new Movie { Name = "Some Movie", ProductionYear = 2001 });
        movie.SetProviderId("RavenDb", "mv-0a1b2c3d");
        var ids = new DatabaseIds(12, Raven: "mv-0a1b2c3d");
        Assert.Equal(movie.Id, Matcher([], [], [otherMovie, movie]).Match(Movie(ids)));

        // Without a Raven id in the library, the other ids still decide.
        Assert.Equal(otherMovie.Id, Matcher([], [], [otherMovie]).Match(Movie(ids)));
    }

    [Fact]
    public void A_movie_without_ids_still_matches_by_title()
    {
        var movie = With(new Movie { Name = "Some Movie", ProductionYear = 2001 });

        Assert.Equal(movie.Id, Matcher([], [], [movie]).Match(Movie(new DatabaseIds(12))));
    }

    [Fact]
    public void A_movie_filed_as_a_special_matches_by_imdb_id()
    {
        var show = With(new Series { Name = "Show C" });
        var special = Ep(show, season: 0);
        special.SetProviderId(MetadataProvider.Imdb, "tt0000034");

        Assert.Equal(special.Id, Matcher([show], [special], []).Match(Movie(new DatabaseIds(12, "tt0000034"))));
    }

    [Fact]
    public void A_show_matches_by_id_whatever_it_is_called()
    {
        var show = With(new Series { Name = "Serie B" }, (MetadataProvider.Tmdb, "33"));
        var episode = Ep(show);
        var matcher = Matcher([show], [episode], []);
        var entry = new WatchOrderEntry("Show B", 1, 1, null, 2016);

        Assert.Equal(episode.Id, matcher.Match(entry));
        Assert.True(matcher.HasSeries(entry));
        Assert.Empty(matcher.MissingSeries);
    }

    [Fact]
    public void Same_named_shows_keep_their_own_ids()
    {
        var old = With(new Series { Name = "x" }, (MetadataProvider.Tvdb, "111"));
        var revival = With(new Series { Name = "y" }, (MetadataProvider.Tvdb, "222"));
        Episode a = Ep(old), b = Ep(revival);
        var matcher = Matcher([old, revival], [a, b], []);

        Assert.Equal(a.Id, matcher.Match(new WatchOrderEntry("Show A", 1, 1, null, 2005, SeriesYear: 2005)));
        Assert.Equal(b.Id, matcher.Match(new WatchOrderEntry("Show A", 1, 1, null, 2023, SeriesYear: 2023)));
        Assert.Equal(a.Id, matcher.Match(new WatchOrderEntry("Show A", 1, 1, null, 2010))); // aired before the revival
    }

    [Fact]
    public void A_series_alias_beats_the_id()
    {
        var byId = With(new Series { Name = "Show B" }, (MetadataProvider.Tmdb, "33"));
        var chosen = With(new Series { Name = "My Copy" });
        Episode a = Ep(byId), b = Ep(chosen);

        Assert.Equal(b.Id, Matcher([byId, chosen], [a, b], [], "Show B = My Copy").Match(new WatchOrderEntry("Show B", 1, 1, null, 2016)));
    }

    [Fact]
    public void Movie_keys_agree_with_the_python_tool()
    {
        // python3 -c "import ids; print(ids.movie_key(...))" in tools/lists
        Assert.Equal("bdf911454ecb598a", IdStore.MovieKey("Marvel's Some Móvie & Friends: Part 2", 2001));
        Assert.Equal(IdStore.MovieKey("Some Movie", 2001), IdStore.MovieKey("some movie!", 2001));
        Assert.NotEqual(IdStore.MovieKey("Some Movie", 2001), IdStore.MovieKey("Some Movie", 2002));
    }
}
