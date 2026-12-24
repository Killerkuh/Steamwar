/*
 *   This file is a part of the SteamWar software.
 *
 *   Copyright (C) 2026 SteamWar.de-Serverteam
 *
 *   This program is free software: you can redistribute it and/or modify
 *   it under the terms of the GNU Affero General Public License as published by
 *   the Free Software Foundation, either version 3 of the License, or
 *   (at your option) any later version.
 *
 *   This program is distributed in the hope that it will be useful,
 *   but WITHOUT ANY WARRANTY; without even the implied warranty of
 *   MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 *   GNU Affero General Public License for more details.
 *
 *   You should have received a copy of the GNU Affero General Public License
 *   along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

plugins {
    steamwar.kotlin
    alias(libs.plugins.shadow)
    deploy
}

deploy {
    artifact(tasks.shadowJar)
}

tasks.build {
    finalizedBy(tasks.shadowJar)
}

tasks.shadowJar {
    // KotlinCore provides the Kotlin standard library on the server
    dependencies {
        include(project(":HiderCore"))
        include(project(":SchematicDetection"))
        include(project(":SchematicOverlay"))
    }
}

dependencies {
    compileOnly(project(":SpigotCore", "default"))
    compileOnly(project(":KotlinCore", "default"))
    implementation(project(":HiderCore"))
    implementation(project(":SchematicDetection")) {
        isTransitive = false
    }
    implementation(project(":SchematicOverlay")) {
        isTransitive = false
    }

    compileOnly(libs.paperapi)
    compileOnly(libs.nms)
    compileOnly(libs.fawe)
}
