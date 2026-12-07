package com.trigono.app.model

object VersionComparator {
    fun isNewer(candidate: String, current: String): Boolean {
        return compare(candidate, current) > 0
    }

    fun compare(left: String, right: String): Int {
        val aParts = left.trim().removePrefix("v").split(".", "-", "_")
        val bParts = right.trim().removePrefix("v").split(".", "-", "_")
        val maxLen = maxOf(aParts.size, bParts.size)
        for (i in 0 until maxLen) {
            val aPart = aParts.getOrElse(i) { "0" }
            val bPart = bParts.getOrElse(i) { "0" }
            val aNum = aPart.toLongOrNull()
            val bNum = bPart.toLongOrNull()
            val cmp = if (aNum != null && bNum != null) {
                aNum.compareTo(bNum)
            } else {
                aPart.compareTo(bPart, ignoreCase = true)
            }
            if (cmp != 0) return cmp
        }
        return 0
    }
}
