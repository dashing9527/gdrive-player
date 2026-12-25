package com.jackma.driveplayer.data.model

enum class SortOrder(val apiValue: String, val label: String) {
    MODIFIED_DESC("folder,modifiedTime desc", "最近修改"),
    MODIFIED_ASC("folder,modifiedTime", "最早修改"),
    NAME_ASC("folder,name", "名称 A-Z"),
    NAME_DESC("folder,name desc", "名称 Z-A")
}
