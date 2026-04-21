package com.billsnap.data

import androidx.room.TypeConverter

class Converters {
    @TypeConverter
    fun recurrenceToString(r: Recurrence): String = r.name

    @TypeConverter
    fun stringToRecurrence(s: String): Recurrence =
        runCatching { Recurrence.valueOf(s) }.getOrDefault(Recurrence.NONE)
}
