package dev.kurucan.vision

import android.graphics.Bitmap

class AppEntry(
    val label: String,
    val component: String,
    val landscape: Boolean,
    /** Two layers: the front layer lifts forward when gazed at. */
    val back: Bitmap,
    val front: Bitmap,
) {
    var backTex = 0
    var frontTex = 0
}
