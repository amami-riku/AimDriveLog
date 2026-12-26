plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

android {
    namespace = "jp.aimdrive.log"
    compileSdk = 35

    defaultConfig {
        applicationId = "jp.aimdrive.log"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"

        // OneDrive 接続用の Microsoft アプリ登録のクライアントID(秘密の値ではない)。空なら接続ボタンは使えない。
        buildConfigField("String", "ONEDRIVE_CLIENT_ID", "\"${providers.gradleProperty("onedriveClientId").getOrElse("").trim()}\"")
    }

    // 端末に直接インストール(サイドロード)するための署名鍵。
    // 毎回同じ鍵で署名しないと上書きインストールできないため、リポジトリに固定の鍵を置いている。
    signingConfigs {
        create("sideload") {
            storeFile = file("signing/sideload.jks")
            storePassword = "aimdrivelog"
            keyAlias = "aimdrivelog"
            keyPassword = "aimdrivelog"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("sideload")
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("sideload")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    androidResources {
        // WebView で読む背景素材(SVG/WebP)は圧縮しない
        noCompress += listOf("webp", "svg")
    }
}

// Room の Gradle プラグインでスキーマを書き出す(ksp の引数で指定すると、debug と release の
// ビルドが同時に同じ JSON を書いて壊れることがある)
room {
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.service)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.play.services.location)
    implementation(libs.androidx.car.app)
    implementation(libs.androidx.webkit)
    // androidx.car.app が古い Fragment を引き込むので、新しい版を明示する
    implementation(libs.androidx.fragment)
    // 運行終了後の自動エクスポート(オフライン中は待って、つながったら書き出す)
    implementation(libs.androidx.work.runtime)
    testImplementation(libs.junit)
    // android.jar の org.json は単体テストでは動かないので、本物を使う
    testImplementation(libs.json)
}
