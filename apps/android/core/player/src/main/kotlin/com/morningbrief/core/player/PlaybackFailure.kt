package com.morningbrief.core.player

/** 播放失败分类：离线、网络、内容源；UI 按类型给出不同主行动。 */
enum class PlaybackErrorKind {
    OFFLINE,
    NETWORK,
    SOURCE,
}

data class PlaybackFailure(
    val kind: PlaybackErrorKind,
    val message: String,
    val codeName: String? = null,
)

object PlaybackErrorClassifier {
    fun classify(codeName: String, offline: Boolean): PlaybackFailure {
        if (offline) {
            return PlaybackFailure(
                kind = PlaybackErrorKind.OFFLINE,
                message = "当前无网络，该节目还没有下载",
                codeName = codeName,
            )
        }
        val networkCodes = setOf(
            "ERROR_CODE_IO_NETWORK_CONNECTION_FAILED",
            "ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT",
            "ERROR_CODE_IO_UNSPECIFIED",
            "ERROR_CODE_TIMEOUT",
        )
        return if (codeName in networkCodes) {
            PlaybackFailure(
                kind = PlaybackErrorKind.NETWORK,
                message = "网络连接失败，请检查网络后重试",
                codeName = codeName,
            )
        } else {
            PlaybackFailure(
                kind = PlaybackErrorKind.SOURCE,
                message = "音频源暂时不可用，请稍后重试",
                codeName = codeName,
            )
        }
    }
}
