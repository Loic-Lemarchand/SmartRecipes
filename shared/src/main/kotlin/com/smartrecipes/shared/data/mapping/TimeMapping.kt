package com.smartrecipes.shared.data.mapping

import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter

/**
 * Conversions d'horodatages entre les trois représentations (design §7.1, §4.1) :
 * - domaine : [Instant] ;
 * - entité Room : `Long` (millisecondes epoch UTC) ;
 * - DTO Supabase : chaîne ISO-8601 (`timestamptz`).
 */
object TimeMapping {

    private val isoFormatter: DateTimeFormatter = DateTimeFormatter.ISO_INSTANT

    fun instantToMillis(instant: Instant): Long = instant.toEpochMilli()
    fun millisToInstant(millis: Long): Instant = Instant.ofEpochMilli(millis)
    fun millisToInstantOrNull(millis: Long?): Instant? = millis?.let(::millisToInstant)

    /** ISO-8601 (« 2026-03-01T10:00:00Z », « …00.123456+00:00 » de PostgREST) → millisecondes epoch. */
    fun isoToMillis(iso: String): Long = isoToInstant(iso).toEpochMilli()

    /** ISO-8601 avec `Z` ou un décalage → [Instant], précision conservée (microsecondes). */
    fun isoToInstant(iso: String): Instant = OffsetDateTime.parse(iso).toInstant()
    fun isoToMillisOrNull(iso: String?): Long? = iso?.let(::isoToMillis)

    /** Millisecondes epoch → ISO-8601 UTC. */
    fun millisToIso(millis: Long): String = isoFormatter.format(Instant.ofEpochMilli(millis))
    fun millisToIsoOrNull(millis: Long?): String? = millis?.let(::millisToIso)
}
