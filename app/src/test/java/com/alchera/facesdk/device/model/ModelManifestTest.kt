package com.alchera.facesdk.device.model

import org.junit.Assert.assertEquals
import org.junit.Test

class ModelManifestTest {
    @Test
    fun parsesManifest() {
        val source = """
            manifest.id=test-model
            sdk.version=1.17.7
            file.model.bin=ABCDEF
        """.trimIndent()

        val manifest = ModelManifest.parse(source.byteInputStream())

        assertEquals("test-model", manifest.id)
        assertEquals("abcdef", manifest.files.getValue("model.bin"))
    }
}

