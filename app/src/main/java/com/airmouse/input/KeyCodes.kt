package com.airmouse.input

object WinVk {
    const val CTRL = 0x11
    const val SHIFT = 0x10
    const val ALT = 0x12
    const val META = 0x5B // Left Windows key
}

/** Parses shortcut strings like "ctrl+shift+s" into (modifiers, keyName). */
fun parseKeyCombo(combo: String): Pair<List<Int>, String> {
    val parts = combo.split("+").map { it.trim().lowercase() }.filter { it.isNotEmpty() }
    if (parts.isEmpty()) return emptyList<Int>() to ""
    val mods = mutableListOf<Int>()
    var mainKey = ""
    for (p in parts) {
        when (p) {
            "ctrl", "control" -> mods.add(WinVk.CTRL)
            "shift" -> mods.add(WinVk.SHIFT)
            "alt" -> mods.add(WinVk.ALT)
            "meta", "win", "cmd", "super" -> mods.add(WinVk.META)
            else -> mainKey = p
        }
    }
    return mods to mainKey
}

/** Xbox 360 button bitmask shared with Windows VirtualGamepadService. */
object GamepadButtons {
    const val A = 1 shl 0
    const val B = 1 shl 1
    const val X = 1 shl 2
    const val Y = 1 shl 3
    const val LB = 1 shl 4
    const val RB = 1 shl 5
    const val BACK = 1 shl 6
    const val START = 1 shl 7
    const val GUIDE = 1 shl 8
    const val LS = 1 shl 9
    const val RS = 1 shl 10
    const val UP = 1 shl 11
    const val DOWN = 1 shl 12
    const val LEFT = 1 shl 13
    const val RIGHT = 1 shl 14
}
