package com.mediumdev.tvremote.atv

/** Android's key codes, as the TV takes them. */
object Keys {
    const val HOME = 3
    const val BACK = 4
    const val DIGIT_0 = 7
    const val UP = 19
    const val DOWN = 20
    const val LEFT = 21
    const val RIGHT = 22
    const val OK = 23
    const val VOLUME_UP = 24
    const val VOLUME_DOWN = 25
    const val POWER = 26
    const val A = 29
    const val COMMA = 55
    const val PERIOD = 56
    const val SPACE = 62
    const val ENTER = 66
    const val DELETE = 67
    const val MINUS = 69
    const val APOSTROPHE = 75
    const val SLASH = 76
    const val AT = 77
    const val SEARCH = 84
    const val PLAY_PAUSE = 85
    const val STOP = 86
    const val NEXT = 87
    const val PREVIOUS = 88
    const val REWIND = 89
    const val FORWARD = 90
    const val MUTE = 164
    const val INFO = 165
    const val CHANNEL_UP = 166
    const val CHANNEL_DOWN = 167
    const val GUIDE = 172
    const val CAPTIONS = 175
    const val SETTINGS = 176
    const val INPUT = 178
    const val RED = 183
    const val GREEN = 184
    const val YELLOW = 185
    const val BLUE = 186
    const val AUDIO = 222
    const val SLEEP = 223
    const val WAKE = 224

    /** A key that types this character, for screens with a keyboard of their own; null when there is none. */
    fun typing(c: Char): Int? = when (c) {
        in 'a'..'z' -> A + (c - 'a')
        in 'A'..'Z' -> A + (c - 'A')
        in '0'..'9' -> DIGIT_0 + (c - '0')
        ' ' -> SPACE
        '.' -> PERIOD
        ',' -> COMMA
        '-' -> MINUS
        '\'' -> APOSTROPHE
        '/' -> SLASH
        '@' -> AT
        else -> null
    }
}

/** What to do to turn one text into another at the end of a field: delete some, then type some. */
data class Edit(val delete: Int, val insert: String) {
    companion object {
        fun between(old: String, new: String): Edit {
            var same = old.commonPrefixWith(new).length
            // Never between the halves of an emoji.
            if (same > 0 && Character.isHighSurrogate(old[same - 1])) same--
            return Edit(old.codePointCount(same, old.length), new.substring(same))
        }
    }
}
