package app.sutoor.admin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 1.0 hardening: version bookkeeping matches the reader's rule and the Tink keep rules stay in place for R8. */
class ReleaseConfigTest {
    @Test fun versionCodeMatchesName() {
        val name = BuildConfig.VERSION_NAME.removeSuffix("-dev")
        Regex("""^1\.0\.0(?:-rc(\d+))?$""").matchEntire(name)?.let { m ->
            val rc = m.groupValues[1].toIntOrNull()
            if (rc != null) assertEquals(100 + rc, BuildConfig.VERSION_CODE) else assertTrue(BuildConfig.VERSION_CODE >= 110)
            return
        }
        val m = Regex("""^(\d+)\.(\d+)\.(\d+)$""").matchEntire(name) ?: error("unexpected versionName $name")
        val (x, y, z) = m.destructured
        assertEquals(x.toInt() * 100 + y.toInt() * 10 + z.toInt(), BuildConfig.VERSION_CODE)
        assertTrue(BuildConfig.VERSION_CODE >= 110)
    }

    @Test fun tinkKeepRules() {
        val rules = listOf(File("proguard-rules.pro"), File("app/proguard-rules.pro")).first { it.exists() }.readText()
        assertTrue(rules.contains("com.google.crypto.tink.shaded.protobuf.GeneratedMessageLite"))
        assertTrue(rules.contains("-keep class com.google.crypto.tink.**"))
    }
}
