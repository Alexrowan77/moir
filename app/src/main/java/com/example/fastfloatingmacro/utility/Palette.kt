package com.example.fastfloatingmacro.utility

/** Fixed colour choices used by the trigger and marker editors. */
object Palette {

    val values: LongArray = longArrayOf(
        0xCC1B5E9BL,
        0xCC10406CL,
        0xCC1B7F3BL,
        0xCCEF6C00L,
        0xCCB3261EL,
        0xCC6A1B9AL,
        0xCC616161L,
        0xCC000000L,
        0xCCFFFFFFL
    )

    fun indexOf(color: Long): Int {
        val index = values.indexOfFirst { it == color }
        return if (index >= 0) index else 0
    }

    fun colorAt(index: Int): Long = values.getOrElse(index) { values[0] }
}
