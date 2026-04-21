package com.billsnap.data

import java.time.LocalDate

enum class Recurrence(val label: String) {
    NONE("One-time"),
    WEEKLY("Weekly"),
    FORTNIGHTLY("Fortnightly"),
    MONTHLY("Monthly"),
    QUARTERLY("Quarterly"),
    YEARLY("Yearly");

    fun advance(date: LocalDate): LocalDate = when (this) {
        NONE -> date
        WEEKLY -> date.plusWeeks(1)
        FORTNIGHTLY -> date.plusWeeks(2)
        MONTHLY -> date.plusMonths(1)
        QUARTERLY -> date.plusMonths(3)
        YEARLY -> date.plusYears(1)
    }
}
