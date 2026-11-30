package eu.reluxgroup.landian.core.policy

import kotlinx.serialization.Serializable
import java.time.DayOfWeek
import java.time.LocalDateTime
import eu.reluxgroup.landian.rust.WorkScheduleConfig as RustWorkScheduleConfig
import eu.reluxgroup.landian.rust.isWithinWorkHours as rustIsWithinWorkHours
import eu.reluxgroup.landian.rust.packagesToFreezeOutsideHours as rustPackagesToFreezeOutsideHours

/**
 * Work Hours Schedule configuration ("Arbeitszeit-Plan").
 * Evaluation and package freeze filtering delegate directly to Rust (`landian-core`).
 */
@Serializable
data class WorkScheduleConfig(
    val enabled: Boolean = false,
    val startHour: Int = 8,
    val startMinute: Int = 30,
    val endHour: Int = 18,
    val endMinute: Int = 0,
    /** ISO day numbers: 1 = Monday .. 7 = Sunday */
    val activeDaysIso: Set<Int> = setOf(1, 2, 3, 4, 5),
    val exemptPackages: Set<String> = emptySet(),
) {
    fun toRust(): RustWorkScheduleConfig = RustWorkScheduleConfig(
        enabled = enabled,
        startHour = startHour.coerceIn(0, 23).toUByte(),
        startMinute = startMinute.coerceIn(0, 59).toUByte(),
        endHour = endHour.coerceIn(0, 23).toUByte(),
        endMinute = endMinute.coerceIn(0, 59).toUByte(),
        activeDaysIso = activeDaysIso.filter { it in 1..7 }.map { it.toByte() }.toByteArray(),
        exemptPackages = exemptPackages.toList(),
    )

    companion object {
        fun fromRust(rust: RustWorkScheduleConfig): WorkScheduleConfig = WorkScheduleConfig(
            enabled = rust.enabled,
            startHour = rust.startHour.toInt(),
            startMinute = rust.startMinute.toInt(),
            endHour = rust.endHour.toInt(),
            endMinute = rust.endMinute.toInt(),
            activeDaysIso = rust.activeDaysIso.map { it.toInt() }.toSet(),
            exemptPackages = rust.exemptPackages.toSet(),
        )
    }
}

object WorkScheduleEvaluator {
    fun isWithinWorkHours(config: WorkScheduleConfig, now: LocalDateTime): Boolean =
        rustIsWithinWorkHours(
            config = config.toRust(),
            isoDayOfWeek = now.dayOfWeek.value.toUByte(),
            hour = now.hour.toUByte(),
            minute = now.minute.toUByte(),
        )

    fun packagesToFreezeOutsideHours(
        installedWorkPackages: Collection<String>,
        exemptPackages: Set<String>,
        selfPackageName: String,
    ): List<String> = rustPackagesToFreezeOutsideHours(
        installedWorkPackages = installedWorkPackages.toList(),
        exemptPackages = exemptPackages.toList(),
        selfPackageName = selfPackageName,
    )

    fun formatDayShort(isoDay: Int): String = DayOfWeek.of(isoDay).name.take(2)
}
