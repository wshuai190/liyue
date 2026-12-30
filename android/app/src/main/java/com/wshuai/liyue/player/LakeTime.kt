package com.wshuai.liyue.player

// MusicLake 6f679c6 utils/FormatUtil.kt, Apache-2.0. Extracted time formatter only.
internal object LakeTime {
    fun formatTime(time: Long): String {
        var temp = time
        // TODO Auto-generated method stub
        if (temp == 0L) {
            return "00:00"
        }
        temp /= 1000
        val s = (temp % 60) // s秒
        val m = (temp / 60 % 60) //m分
        val h = (temp / 60 / 60 % 24) //h小时s
        return if (h > 0) {
            "${if (h > 9) "$h" else "0$h"}:${if (m > 9) "$m" else "0$m"}:${if (s > 9) "$s" else "0$s"}"
        } else {
            "${if (m > 9) "$m" else "0$m"}:${if (s > 9) "$s" else "0$s"}"
        }
    }
}
