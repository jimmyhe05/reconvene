package com.reconvene.data.local

import androidx.room.TypeConverter
import com.reconvene.data.model.PodMember
import com.reconvene.data.model.PodMode
import com.reconvene.data.model.QuickState
import kotlinx.serialization.json.Json
import java.time.Instant

class Converters {
    @TypeConverter
    fun instantToMillis(value: Instant): Long = value.toEpochMilli()

    @TypeConverter
    fun millisToInstant(value: Long): Instant = Instant.ofEpochMilli(value)

    @TypeConverter
    fun membersToJson(value: List<PodMember>): String = Json.encodeToString(value)

    @TypeConverter
    fun jsonToMembers(value: String): List<PodMember> = Json.decodeFromString(value)

    @TypeConverter
    fun stringsToJson(value: List<String>): String = Json.encodeToString(value)

    @TypeConverter
    fun jsonToStrings(value: String): List<String> = Json.decodeFromString(value)

    @TypeConverter
    fun modeToName(value: PodMode): String = value.name

    // Room's own enum converter throws on a name it doesn't know, and rows saved before the vibes
    // were merged can say COORDINATE.
    @TypeConverter
    fun nameToMode(value: String): PodMode = PodMode.fromStored(value) ?: PodMode.QUIET

    // Stored by name, and a name this build doesn't know is dropped.
    @TypeConverter
    fun statesToJson(value: Map<String, QuickState>): String = Json.encodeToString(value.mapValues { (_, state) -> state.name })

    @TypeConverter
    fun jsonToStates(value: String): Map<String, QuickState> =
        Json.decodeFromString<Map<String, String>>(value).mapNotNull { (uid, name) -> QuickState.fromStored(name)?.let { uid to it } }.toMap()
}
