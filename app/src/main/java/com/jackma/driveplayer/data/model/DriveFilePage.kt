package com.jackma.driveplayer.data.model

data class DriveFilePage(
    val files: List<DriveFile>,
    val nextPageToken: String?
)
