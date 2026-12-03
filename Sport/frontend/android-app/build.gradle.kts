import java.net.URI

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val sportLocalDemo = providers.environmentVariable("SPORT_LOCAL_DEMO")
    .orElse(providers.gradleProperty("SPORT_LOCAL_DEMO"))
    .map { it.equals("true", ignoreCase = true) || it == "1" }
    .orElse(false)
    .get()
val sportCloudUrl = providers.environmentVariable("SPORT_CLOUD_URL")
    .orElse(providers.gradleProperty("SPORT_CLOUD_URL"))
    .orElse("https://myobalance-duo-d1g8u7yyg03e9b2c8-1437600415.ap-shanghai.app.tcloudbase.com")
    .get()
run {
    val parsed = URI(sportCloudUrl)
    val localDemoOrigin = sportLocalDemo && parsed.scheme == "http" && parsed.host in setOf("127.0.0.1", "localhost")
    require((parsed.scheme == "https" || localDemoOrigin) && parsed.host != null && parsed.userInfo == null && parsed.query == null && parsed.fragment == null) {
        "SPORT_CLOUD_URL must be HTTPS, except loopback HTTP when SPORT_LOCAL_DEMO=true"
    }
}
val sportCloudUrlLiteral = "\"${sportCloudUrl.replace("\\", "\\\\").replace("\"", "\\\"")}\""

android {
    namespace = "com.myobalance.duo"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.myobalance.duo"
        minSdk = 26
        targetSdk = 35
        versionCode = 2
        versionName = "0.2.0-product-split"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    flavorDimensions += "product"
    productFlavors {
        create("rehab") {
            dimension = "product"
            versionCode = 6
            versionName = "0.6.0-task-journey"
            applicationId = "com.myobalance.duorehab.preview"
            resValue("string", "app_name", "肌衡 Rehab 内测")
            buildConfigField("boolean", "IS_SPORT", "false")
            buildConfigField("String", "CLOUD_URL", "\"https://myobalance-duo-304828-11-1437600415.sh.run.tcloudbase.com\"")
        }
        create("sport") {
            dimension = "product"
            versionCode = 10
            versionName = "1.1.1"
            applicationId = "com.myobalance.duosport.preview"
            resValue("string", "app_name", "竞衡")
            buildConfigField("boolean", "IS_SPORT", "true")
            buildConfigField("String", "CLOUD_URL", sportCloudUrlLiteral)
            buildConfigField("boolean", "LOCAL_DEMO", sportLocalDemo.toString())
        }
    }
    buildFeatures { compose = true; buildConfig = true }
    sourceSets.getByName("sport") { assets.srcDir("../../Figures") }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.03.01"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.navigation:navigation-compose:2.8.9")
    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    androidTestImplementation(platform("androidx.compose:compose-bom:2025.03.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
