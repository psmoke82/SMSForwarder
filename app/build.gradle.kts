import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.Properties
import java.util.TimeZone

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

fun getGitCommitCount(): Int {
    return try {
        val commitCountProvider = providers.exec {
            commandLine("git", "rev-list", "--count", "HEAD")
        }.standardOutput.asText
        commitCountProvider.get().trim().toIntOrNull() ?: 1
    } catch (e: Exception) {
        1
    }
}

// 서명 키스토어 경로. SoundLog 등 다른 앱과 동일한 키를 공유하므로 각 저장소 안이 아니라
// Projects 공용 폴더에 둔다. git 추적 대상이 아니며, 유실 시 기존 설치본 업데이트가 불가능해진다.
//
// 기본값은 홈 디렉터리 기준이라 Windows 계정명이 바뀌어도 따라간다. 다만 프로젝트를 홈 바깥
// (다른 드라이브 등)에 두는 배치에서는 아래 우선순위로 경로를 주입해 덮어쓸 수 있다.
//   1) -PsigningKeystore=... 명령행 옵션 또는 gradle.properties
//   2) local.properties 의 signingKeystore= 항목 (git 추적 대상이 아님)
//   3) ANDROID_SIGNING_KEYSTORE 환경변수
//   4) 기본 경로 (~/Projects/keystore/debug.keystore)
// Gradle은 local.properties 를 프로젝트 프로퍼티로 자동 로드하지 않으므로 직접 읽는다.
val signingKeystorePath: String = run {
    val fromLocalProperties = rootProject.file("local.properties")
        .takeIf { it.exists() }
        ?.let { f ->
            Properties().apply { f.inputStream().use { load(it) } }
                .getProperty("signingKeystore")
        }
        ?.takeIf { it.isNotBlank() }

    (project.findProperty("signingKeystore") as String?)?.takeIf { it.isNotBlank() }
        ?: fromLocalProperties
        ?: System.getenv("ANDROID_SIGNING_KEYSTORE")?.takeIf { it.isNotBlank() }
        ?: "${System.getProperty("user.home")}/Projects/keystore/debug.keystore"
}

android {
    namespace = "io.github.psmoke82.smsforwarder"
    compileSdk = 37

    defaultConfig {
        applicationId = "io.github.psmoke82.smsforwarder"
        minSdk = 24
        targetSdk = 35
        val commitCount = getGitCommitCount()
        versionCode = commitCount
        versionName = "1.2.10"
        val kst = TimeZone.getTimeZone("Asia/Seoul")
        val currentDate = SimpleDateFormat("yyyy-MM-dd", Locale.KOREA).apply { timeZone = kst }.format(Date())
        buildConfigField("String", "BUILD_DATE", "\"$currentDate\"")
        // HHmm shown after "(*Test ver." in debug builds; pass -PtestStamp=HHmm to match the test APK file name.
        val testStamp = (project.findProperty("testStamp") as String?)?.takeIf { it.isNotBlank() }
            ?: SimpleDateFormat("HHmm", Locale.KOREA).apply { timeZone = kst }.format(Date())
        buildConfigField("String", "TEST_STAMP", "\"$testStamp\"")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        // 기본 debug 키스토어(~/.android)가 아니라 Projects 공용 경로를 명시한다.
        // release도 이 설정을 재사용해(아래 참조) 릴리즈 간 업그레이드 서명을 고정한다.
        getByName("debug") {
            storeFile = file(signingKeystorePath)
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // No dedicated release keystore exists for this project; past "-rel.apk" builds
            // were actually assembleDebug output renamed, signed with the local debug
            // keystore (Projects/keystore/debug.keystore). Wiring the same signingConfig here makes
            // assembleRelease produce an installable, non-debuggable APK with a matching
            // signature, so it upgrades in place over previously sideloaded versions instead
            // of being rejected as unsigned or as a signature mismatch.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }}

androidComponents {
    onVariants { variant ->
        val fileName = "SMSForwarder-v${android.defaultConfig.versionName}-rel.apk"
        variant.outputs.forEach { output ->
            if (output is com.android.build.api.variant.impl.VariantOutputImpl) {
                output.outputFileName.set(fileName)
            }
        }
    }
}

ksp {
    // Exported schema JSON is the baseline future migrations are written and tested against.
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.glance.appwidget)
    implementation(libs.androidx.glance.material3)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    implementation(libs.core.ktx)
    ksp(libs.androidx.room.compiler)

    // DataStore & JSON
    implementation("com.google.code.gson:gson:2.10.1")
    implementation("androidx.datastore:datastore-preferences:1.1.1")

    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}