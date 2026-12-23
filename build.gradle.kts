plugins {
    alias(libs.plugins.ktlint)
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.serialization) apply false
}

group = "ru.Maxzet2"
version = libs.versions.nexo.get()

subprojects {
    apply(plugin = "org.jlleitschuh.gradle.ktlint")
}

allprojects {
    extensions.configure<org.jlleitschuh.gradle.ktlint.KtlintExtension> {
        filter {
            exclude {
                it.file
                    .toPath()
                    .normalize()
                    .startsWith(
                        layout.buildDirectory
                            .get()
                            .asFile
                            .toPath(),
                    )
            }
        }
    }
}
