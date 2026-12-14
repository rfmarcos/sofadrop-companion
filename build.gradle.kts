buildscript {
    dependencies {
        classpath(libs.kotlin.bom)
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
}
