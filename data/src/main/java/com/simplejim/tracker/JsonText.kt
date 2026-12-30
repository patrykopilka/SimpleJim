package com.simplejim.tracker

// A JSON escape can decode to half of a UTF-16 pair even in a valid UTF-8 file.
// SQLite would replace it on write. Check the decoded text without copying large fields.
internal fun String.hasUnpairedSurrogate(): Boolean {
    var index = 0
    while (index < length) {
        val unit = this[index++]
        if (unit.isLowSurrogate()) return true
        if (unit.isHighSurrogate()) {
            if (index == length || !this[index].isLowSurrogate()) return true
            index++
        }
    }
    return false
}
