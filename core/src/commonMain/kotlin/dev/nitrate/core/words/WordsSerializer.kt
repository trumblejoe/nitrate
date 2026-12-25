package dev.nitrate.core.words

import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * [Words] kept as JSON (in stored results and reports): `{"k": key, "a": [args], "n": count, "o": otherwise}`, an
 * argument a string or number as it is, more words as `{"w": …}`, a [Clock] as `{"clock": [h, m]}`,
 * a [Weekday] as `{"day": d, "short": true}` and a [DayDate] as `{"date": n, "short": true}`; a plain string reads as [Words.plain]. JSON only.
 */
object WordsSerializer : KSerializer<Words> {
    override val descriptor: SerialDescriptor = SerialDescriptor("dev.nitrate.core.words.Words", JsonObject.serializer().descriptor)

    override fun serialize(encoder: Encoder, value: Words) {
        val json = encoder as? JsonEncoder ?: error("Words are kept as JSON only") // English on purpose: an internal fault, for logs
        json.encodeJsonElement(toJson(value))
    }

    override fun deserialize(decoder: Decoder): Words {
        val json = decoder as? JsonDecoder ?: error("Words are kept as JSON only") // English on purpose: an internal fault, for logs
        // Text kept before it was words (an older build's stored settings) reads as that text.
        return when (val e = json.decodeJsonElement()) {
            is JsonObject -> fromJson(e)
            is JsonPrimitive -> Words.plain(e.content)
            else -> Words.NONE
        }
    }

    fun toJson(w: Words): JsonObject = buildJsonObject {
        put("k", w.key)
        if (w.args.isNotEmpty()) put("a", JsonArray(w.args.map(::argToJson)))
        w.count?.let { put("n", it) }
        w.otherwise?.let { put("o", it) }
    }

    fun fromJson(o: JsonObject): Words = Words(
        key = o["k"]?.jsonPrimitive?.content.orEmpty(),
        args = o["a"]?.jsonArray?.map(::argFromJson).orEmpty(),
        count = o["n"]?.jsonPrimitive?.intOrNull,
        otherwise = o["o"]?.jsonPrimitive?.contentOrNull,
    )

    private fun argToJson(a: Any): JsonElement = when (a) {
        is Words -> buildJsonObject { put("w", toJson(a)) }
        is Clock -> buildJsonObject { put("clock", JsonArray(listOf(JsonPrimitive(a.hour), JsonPrimitive(a.minute)))) }
        is Weekday -> buildJsonObject { put("day", a.day); if (a.short) put("short", true) }
        is DayDate -> buildJsonObject { put("date", a.epochDay); if (a.short) put("short", true) }
        is Number -> JsonPrimitive(a)
        is Boolean -> JsonPrimitive(a)
        else -> JsonPrimitive(a.toString())
    }

    private fun argFromJson(e: JsonElement): Any = when (e) {
        is JsonObject -> when {
            "w" in e -> fromJson(e.getValue("w").jsonObject)
            "clock" in e -> e.getValue("clock").jsonArray.let { Clock(it[0].jsonPrimitive.int, it[1].jsonPrimitive.int) }
            "day" in e -> Weekday(e.getValue("day").jsonPrimitive.int, e["short"]?.jsonPrimitive?.booleanOrNull == true)
            "date" in e -> DayDate(e.getValue("date").jsonPrimitive.long, e["short"]?.jsonPrimitive?.booleanOrNull == true)
            else -> e.toString()
        }
        is JsonPrimitive -> when {
            e.isString -> e.content
            e is JsonNull -> ""
            else -> e.intOrNull ?: e.longOrNull ?: e.booleanOrNull ?: e.doubleOrNull ?: e.content
        }
        else -> e.toString()
    }
}
