package com.alchera.facesdk.device.model

import java.io.InputStream
import java.util.Properties

data class ModelManifest(
    val id: String,
    val sdkVersion: String,
    val files: Map<String, String>,
) {
    companion object {
        fun parse(input: InputStream): ModelManifest {
            val properties = Properties().apply { input.use { load(it) } }
            val id = requireNotNull(properties.getProperty("manifest.id")) {
                "manifest.id가 없습니다."
            }
            val sdkVersion = requireNotNull(properties.getProperty("sdk.version")) {
                "sdk.version이 없습니다."
            }
            val files = properties.stringPropertyNames()
                .asSequence()
                .filter { it.startsWith("file.") }
                .associate { key -> key.removePrefix("file.") to properties.getProperty(key).lowercase() }
            require(files.isNotEmpty()) { "model file 목록이 없습니다." }
            return ModelManifest(id, sdkVersion, files.toSortedMap())
        }
    }
}
