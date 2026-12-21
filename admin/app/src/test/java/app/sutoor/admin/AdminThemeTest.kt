package app.sutoor.admin

import app.sutoor.admin.ui.glass.AdminThemes
import org.junit.Assert.*
import org.junit.Test

class AdminThemeTest {
    @Test fun adminThemesExpose10UniqueDarkAndLightPresetsIncludingSafqa() {
        assertEquals(10, AdminThemes.all.size)
        assertEquals(10, AdminThemes.all.map { it.id }.distinct().size)
        assertTrue(AdminThemes.all.any { it.colors.dark })
        assertTrue(AdminThemes.all.any { !it.colors.dark })
        assertEquals("safqa_obsidian", AdminThemes.byId("nonexistent").id)
        assertEquals("safqa_sand", AdminThemes.byId("safqa_sand").id)
        assertEquals("obsidian_gold", AdminThemes.byId("obsidian_gold").id)
    }
}
