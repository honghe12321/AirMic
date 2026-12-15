plugins { alias(libs.plugins.android.application) }
android {
    namespace = "com.yexinghe.focusprobe"
    compileSdk = 35
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    defaultConfig {
        minSdk = 29
        targetSdk = 35
    }
}
