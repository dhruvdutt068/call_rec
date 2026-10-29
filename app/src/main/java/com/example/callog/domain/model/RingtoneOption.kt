package com.example.callog.domain.model

import android.net.Uri

data class RingtoneOption(
    val title: String,
    val uri: Uri?,
    val isDefault: Boolean = false,
    val isSilent: Boolean = false
) {
    val uriString: String?
        get() = uri?.toString()
}
