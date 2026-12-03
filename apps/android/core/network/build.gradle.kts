plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.serialization)
}

// 公网候选可在构建时用 -Pmorningbrief.prodBaseUrls=<url1>,<url2> 覆盖，避免改源码。
// 默认只放当前生产节点；不要加入与生产数据不一致的历史节点，避免竞速命中旧库。
val prodBaseUrlsConfig = providers.gradleProperty("morningbrief.prodBaseUrls")
    .getOrElse("https://desktop-g10o4nl.tailbca47.ts.net/news/api/v1/")
    .replace("\"", "\\\"")

android {
    namespace = "com.morningbrief.core.network"
    compileSdk = 35

    defaultConfig {
        minSdk = 26
        buildConfigField("String", "PROD_BASE_URLS", "\"$prodBaseUrlsConfig\"")
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    // ServerDiscovery 单测会触发 android.util.Log；返回默认值即可，不需要 Robolectric。
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}


dependencies {
    api(libs.retrofit)
    api(libs.okhttp)
    api(libs.kotlinx.serialization.json)
    // ServerDiscovery 需要挂起竞速探测（与 core:data 同一版本族）
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.retrofit.kotlinx.serialization)
    implementation(libs.okhttp.logging)

    testImplementation(libs.junit)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.okhttp.tls)
}
