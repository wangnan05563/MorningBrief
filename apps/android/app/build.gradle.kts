import java.time.LocalDate
import java.time.format.DateTimeFormatter

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.kapt)
    alias(libs.plugins.hilt)
}

fun versionCodeOfPatch(patch: String?): Int? {
    if (patch.isNullOrBlank()) return null
    val parts = patch.split('-')
    if (parts.size != 2) return null
    val date = parts[0].takeLast(6).toIntOrNull() ?: return null
    val seq = parts[1].toIntOrNull() ?: return null
    return date * 1000 + seq
}

val versionPatch = providers.gradleProperty("versionPatch").orNull?.takeIf { it.isNotBlank() }
val localPatch = rootProject.file(".build-state/patch.txt")
    .takeIf { it.isFile }
    ?.readText()
    ?.trim()
    ?.takeIf { it.isNotEmpty() }
// T08889：无补丁构建不再用 +999 哨兵（它高于当天任何生产补丁包，会让更新链路永远"已是最新"）。
// 同日补丁从 *1000+1 起编，本地无补丁包固定落在 *1000，天然低于当日发布包。
val plainVersionCode = versionCodeOfPatch(localPatch)
    ?: (LocalDate.now().format(DateTimeFormatter.ofPattern("yyMMdd")).toInt() * 1000)
val resolvedVersionCode = versionCodeOfPatch(versionPatch) ?: plainVersionCode
// T08889：versionName 与 versionCode 同源，避免出现 versionCode 带补丁、名字却是裸 1.0.0 的错位。
val resolvedVersionLabel = versionPatch ?: localPatch ?: "local"
if (versionPatch == null && localPatch == null) {
    logger.warn(
        "[version] 未找到 .build-state/patch.txt 或 -PversionPatch，本次为本地开发版本：" +
            "versionCode=$resolvedVersionCode，versionName=1.0.0-local（不参与在线更新测试）。",
    )
}

val keystoreFile = providers.gradleProperty("keystoreFile").orNull?.takeIf { it.isNotBlank() }
val keystorePassword = providers.gradleProperty("keystorePassword").orNull?.takeIf { it.isNotBlank() }
val keyAliasName = providers.gradleProperty("keyAlias").orNull?.takeIf { it.isNotBlank() }
val keyPasswordValue = providers.gradleProperty("keyPassword").orNull?.takeIf { it.isNotBlank() }
// T06375：OTA 清单地址随构建注入，默认当前生产 Funnel；测试可用
// -Pmorningbrief.updateManifestUrl=https://.../news/ota/update-manifest.json 覆盖。
val updateManifestUrl = providers.gradleProperty("morningbrief.updateManifestUrl").orNull
    ?.takeIf { it.isNotBlank() }
    ?: "https://desktop-g10o4nl.tailbca47.ts.net/news/ota/update-manifest.json"

hilt {
    // 骨架阶段关闭跨模块聚合，避免本机 android.jar 在 AggregatedPackagesTransform
    // 上的已知解析问题；业务代码落地后可重新评估开启。
    enableAggregatingTask = false
}

android {
    namespace = "com.morningbrief.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.morningbrief.app"
        minSdk = 26
        targetSdk = 35
        versionCode = resolvedVersionCode
        versionName = "1.0.0-$resolvedVersionLabel"
        buildConfigField("String", "UPDATE_MANIFEST_URL", "\"$updateManifestUrl\"")
        resourceConfigurations += listOf("zh")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"    }

    signingConfigs {
        if (!keystoreFile.isNullOrBlank() && !keystorePassword.isNullOrBlank() && !keyAliasName.isNullOrBlank()) {
            create("release") {
                storeFile = file(keystoreFile)
                storePassword = keystorePassword
                keyAlias = keyAliasName
                keyPassword = keyPasswordValue ?: keystorePassword
            }
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
    }

    packaging {
        resources.excludes += setOf(
            "META-INF/AL2.0",
            "META-INF/LGPL2.1",
            "META-INF/LICENSE*",
            "META-INF/NOTICE*",
        )
    }
}

dependencies {
    implementation(project(":core:model"))
    implementation(project(":core:common"))
    implementation(project(":core:network"))
    implementation(project(":core:database"))
    implementation(project(":core:datastore"))
    implementation(project(":core:data"))
    implementation(project(":core:player"))
    implementation(project(":core:designsystem"))
    implementation(project(":feature:home"))
    implementation(project(":feature:detail"))
    implementation(project(":feature:player"))
    implementation(project(":feature:library"))
    implementation(project(":feature:course"))
    implementation(project(":feature:search"))
    implementation(project(":feature:profile"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.work.runtime.ktx)

    implementation(libs.hilt.android)
    kapt(libs.hilt.compiler)

    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    testImplementation(libs.junit)

    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation("androidx.work:work-testing:2.10.0")
}
