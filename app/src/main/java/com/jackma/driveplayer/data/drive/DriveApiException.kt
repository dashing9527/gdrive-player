package com.jackma.driveplayer.data.drive

sealed class DriveApiException(
    message: String,
    cause: Throwable? = null
) : Exception(message, cause) {
    class NetworkError(
        message: String = "网络连接失败，请检查网络或代理设置",
        cause: Throwable? = null
    ) : DriveApiException(message, cause)

    class Unauthorized(
        message: String = "登录已过期或授权失败，请重新登录"
    ) : DriveApiException(message)

    class Forbidden(
        message: String = "无权限访问该文件或 Google Cloud 未启用 Drive API"
    ) : DriveApiException(message)

    class NotFound(
        message: String = "文件不存在或已被删除"
    ) : DriveApiException(message)

    class ApiError(
        val code: Int,
        message: String
    ) : DriveApiException(message)
}
