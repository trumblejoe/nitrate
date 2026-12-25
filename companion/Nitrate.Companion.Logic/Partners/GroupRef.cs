using System.Diagnostics.CodeAnalysis;
using System.Text.Json;
using System.Text.Json.Serialization;

namespace Nitrate.Companion.Partners;

/// <summary>
/// What a group's progress is counted for: one of its titles, at the group's own pace or on its
/// broadcast schedule, each with a record of its own. Written "group~title" or
/// "group~title~broadcast"; the group's id alone while it has just the one, or when nobody said
/// which (<see cref="PartnerHub"/> then finds the one the part is next in).
/// </summary>
/// <param name="Group">The watch group.</param>
/// <param name="Title">The title (empty: not said).</param>
/// <param name="Broadcast">Its broadcast schedule, rather than the group's own pace.</param>
[JsonConverter(typeof(Json))]
public readonly record struct GroupRef(Guid Group, Guid Title = default, bool Broadcast = false) : IParsable<GroupRef>
{
    private const string OnBroadcast = "broadcast";

    /// <summary>A whole group, whichever of its titles.</summary>
    public static implicit operator GroupRef(Guid group) => new(group);

    /// <inheritdoc />
    public static GroupRef Parse(string s, IFormatProvider? provider = null) =>
        TryParse(s, provider, out var r) ? r : throw new FormatException("Not a watch group");

    /// <inheritdoc />
    public static bool TryParse([NotNullWhen(true)] string? s, IFormatProvider? provider, out GroupRef result)
    {
        result = default;
        var parts = (s ?? string.Empty).Split('~');
        var title = Guid.Empty;
        if (parts.Length > 3 || !Guid.TryParse(parts[0], out var group) || (parts.Length > 1 && !Guid.TryParse(parts[1], out title))
            || (parts.Length > 2 && parts[2] != OnBroadcast))
        {
            return false;
        }

        result = new GroupRef(group, title, parts.Length > 2);
        return true;
    }

    /// <inheritdoc />
    public override string ToString() => Title == Guid.Empty ? $"{Group:D}" : Broadcast ? $"{Group:D}~{Title:D}~{OnBroadcast}" : $"{Group:D}~{Title:D}";

    private sealed class Json : JsonConverter<GroupRef>
    {
        public override GroupRef Read(ref Utf8JsonReader reader, Type typeToConvert, JsonSerializerOptions options) =>
            reader.TokenType == JsonTokenType.String && TryParse(reader.GetString(), null, out var r) ? r : throw new JsonException("Not a watch group");

        public override void Write(Utf8JsonWriter writer, GroupRef value, JsonSerializerOptions options) => writer.WriteStringValue(value.ToString());
    }
}
