package com.morningbrief.core.network

/**
 * 标记无需 Access Token 的接口。AuthInterceptor 仅在 Retrofit 调用上读取该注解，
 * 因此直接构造的 OkHttp 请求仍会按默认策略附加令牌。
 */
@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
annotation class PublicEndpoint
