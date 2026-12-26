// SPDX-License-Identifier: GPL-3.0-only
package tv.jumpflix.data

enum class Autoplay(val seconds: Int) {
    Off(0), Short(5), Default(8), Long(15);

    companion object {
        fun fromSeconds(value: Int?) = entries.firstOrNull { it.seconds == value } ?: Default
    }
}
