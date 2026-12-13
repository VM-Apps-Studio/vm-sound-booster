package com.kaushal.vmsoundbooster

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Dictionary + manifest rules checked on the source files. */
class ResourcesTest {
    private fun root(): File {
        var f = File("").absoluteFile
        while (!File(f, "src/main/AndroidManifest.xml").exists()) f = f.parentFile ?: error("app dir not found")
        return f
    }
    private fun keys(f: File) = Regex("<string name=\"([a-z0-9_]+)\"").findAll(f.readText()).map { it.groupValues[1] }.toSet()

    @Test fun everyStringHasHindi() {
        val en = keys(File(root(), "src/main/res/values/strings.xml"))
        val hi = keys(File(root(), "src/main/res/values-hi/strings.xml"))
        val allowedEnglishOnly = setOf("app_name", "widget_label", "fgs_reason")
        val missing = en - hi - allowedEnglishOnly
        assertTrue("Missing Hindi: $missing", missing.isEmpty())
        assertTrue(hi.size > 250)
    }

    @Test fun codeUsesOnlyExistingStrings() {
        val en = keys(File(root(), "src/main/res/values/strings.xml"))
        val used = File(root(), "src/main/java").walk().filter { it.extension == "kt" }
            .flatMap { Regex("R\\.string\\.([a-z0-9_]+)").findAll(it.readText()).map { m -> m.groupValues[1] } }.toSet()
        val missing = used - en
        assertTrue("Unknown string ids: $missing", missing.isEmpty())
    }

    @Test fun noInternetPermission() {
        val m = File(root(), "src/main/AndroidManifest.xml").readText()
        assertFalse(Regex("uses-permission android:name=\"android.permission.INTERNET\" />").containsMatchIn(m))
        assertTrue(m.contains("android.permission.INTERNET\" tools:node=\"remove\""))
    }
}
