package app.sutoor.admin

import app.sutoor.admin.ui.glass.AdminThemes
import org.junit.Assert.*
import org.junit.Test

class AdminThemeTest {
    @Test fun adminThemesExpose8UniqueDarkAndLightPresets() {
        assertEquals(8, AdminThemes.all.size)
        assertEquals(8, AdminThemes.all.map { it.id }.distinct().size)
        assertTrue(AdminThemes.all.any { it.colors.dark })
        assertTrue(AdminThemes.all.any { !it.colors.dark })
        assertEquals("control_teal", AdminThemes.byId("nonexistent").id)
        assertEquals("obsidian_gold", AdminThemes.byId("obsidian_gold").id)
    }
}
