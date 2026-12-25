using Nitrate.Companion.Partners;

namespace Nitrate.Companion.Tests;

/// <summary>A group's progress across all its titles, for the tests that don't tell them apart.</summary>
internal static class GroupViews
{
    extension(GroupView g)
    {
        public IReadOnlyList<Guid> Mine => g.Titles!.SelectMany(t => t.Mine).Distinct().ToList();

        public IReadOnlyList<ResumeView> Resume => g.Titles!.SelectMany(t => t.Resume).ToList();

        public IReadOnlyList<FinishedView> Finished => g.Titles!.SelectMany(t => t.Finished).ToList();

        public IReadOnlyList<Guid> BreaksPassed => g.Titles!.SelectMany(t => t.BreaksPassed).ToList();
    }
}
