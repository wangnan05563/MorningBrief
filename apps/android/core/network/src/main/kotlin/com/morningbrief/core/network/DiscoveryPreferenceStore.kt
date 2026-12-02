package com.morningbrief.core.network

/**
 * 服务端地址的持久化端口。
 *
 * network 模块不依赖 datastore（依赖方向：core:data 依赖 network），因此这里只声明接口，
 * 由宿主用 DataStore 实现后注入 [ServerDiscovery]。
 */
interface DiscoveryPreferenceStore {
    /** 用户手动配置的地址（设置页写入），优先级最高。 */
    suspend fun manualBaseUrl(): String?

    suspend fun setManualBaseUrl(url: String?)

    /** 上一次探测成功的地址，冷启动时优先复用，省一次广播探测。 */
    suspend fun lastSuccessBaseUrl(): String?

    suspend fun setLastSuccessBaseUrl(url: String)
}
