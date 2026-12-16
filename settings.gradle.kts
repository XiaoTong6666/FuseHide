/*
 * Copyright (C) 2026 XiaoTong6666
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
import org.apache.tools.ant.DirectoryScanner

if (!DirectoryScanner.getDefaultExcludes().contains("**/.gitattributes")) {
    DirectoryScanner.addDefaultExclude("**/.gitattributes")
}

pluginManagement {
    includeBuild("uihelper/gradle/sfcompose-plugin")
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}
plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}
if (!file("uihelper/settings.gradle.kts").isFile) {
    throw GradleException("The uihelper submodule is not checked out. Run: git submodule update --init --recursive")
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven("https://central.sonatype.com/repository/maven-snapshots/") {
            content {
                includeGroup("io.github.compose-fluent")
            }
        }
    }
    versionCatalogs {
        create("libs") {
            val uihelperVersion = providers.exec {
                workingDir = file("uihelper")
                commandLine("git", "rev-list", "--count", "HEAD")
            }.standardOutput.asText.map { it.trim() }
            library("uihelper", "io.github.xiaotong6666", "uihelper").version(uihelperVersion.get())
        }
    }
}

rootProject.name = "fusehide"
include(":app")
includeBuild("uihelper")
include(":baselineprofile")
