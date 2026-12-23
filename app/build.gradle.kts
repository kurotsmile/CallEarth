import java.util.Properties

plugins {
    id("com.android.application")
}

val admobFile = rootProject.file("admob_ads.txt")
val ads = Properties().apply {
    if (admobFile.isFile) admobFile.reader().use { load(it) }
}
fun adId(key: String) = ads.getProperty(key, "").trim()
val validateAdMob = tasks.register("validateReleaseAdMob") {
    doLast {
        for (key in listOf("ADMOB_APP_ID", "ADMOB_INTERSTITIAL_ID", "ADMOB_REWARDED_ID")) {
            val id = adId(key)
            if (key == "ADMOB_REWARDED_ID" && id.isEmpty()) continue
            val separator = if (key == "ADMOB_APP_ID") "~" else "/"
            check(id.matches(Regex("ca-app-pub-[0-9]{16}${separator}[0-9]{10}")) &&
                    !id.startsWith("ca-app-pub-3940256099942544")) {
                "Missing or invalid production $key in admob_ads.txt"
            }
        }
        check(adId("ADMOB_INTERSTITIAL_ID") != adId("ADMOB_REWARDED_ID")) {
            "Use separate interstitial and rewarded IDs in admob_ads.txt"
        }
    }
}
tasks.matching { it.name == "preReleaseBuild" }.configureEach { dependsOn(validateAdMob) }

android {
    namespace = "com.carrot28.callearth"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.carrot28.callearth"
        minSdk = 24
        targetSdk = 36
        versionCode = 3
        versionName = "1.0.0"
    }

    buildTypes {
        debug {
            manifestPlaceholders["admobAppId"] = "ca-app-pub-3940256099942544~3347511713"
            resValue("string", "ad_interstitial", "ca-app-pub-3940256099942544/1033173712")
            resValue("string", "ad_rewarded", "ca-app-pub-3940256099942544/5224354917")
        }
        release {
            manifestPlaceholders["admobAppId"] = adId("ADMOB_APP_ID")
            resValue("string", "ad_interstitial", adId("ADMOB_INTERSTITIAL_ID"))
            resValue("string", "ad_rewarded", adId("ADMOB_REWARDED_ID"))
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("com.google.android.gms:play-services-ads:25.4.0")
    implementation("com.google.android.ump:user-messaging-platform:4.0.0")
    testImplementation("junit:junit:4.13.2")
}
