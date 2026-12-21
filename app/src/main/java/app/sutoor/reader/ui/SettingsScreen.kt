package app.sutoor.reader.ui

import app.sutoor.reader.integration.LicencesList

import app.sutoor.reader.library.ui.TrackAActivity
import app.sutoor.reader.ui.design.DesignActivity // [track-e]
import app.sutoor.reader.surprises.TappableLogo // [track-e]
import app.sutoor.reader.stats.TrackDActivity // [track-d]
import android.content.Intent
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.os.LocaleListCompat
import app.sutoor.reader.i18n.LanguagePage // [track-c]
import app.sutoor.reader.i18n.UiLanguages // [track-c]
import app.sutoor.reader.i18n.localizedName // [track-c]
import app.sutoor.reader.BuildConfig
import app.sutoor.reader.remote.RemoteSettingsRows // [track-f]
import app.sutoor.reader.R
import app.sutoor.reader.app
import app.sutoor.reader.data.AppSettings
import app.sutoor.reader.data.ReaderSettings
import app.sutoor.reader.reader.ReaderThemes
import app.sutoor.reader.reader.SleepTimer
import app.sutoor.reader.reader.TextActions
import app.sutoor.reader.ui.glass.*
import app.sutoor.reader.community.CommunityActivity
import app.sutoor.reader.community.CommunityStore
import app.sutoor.reader.community.SmartBannersEngine
import app.sutoor.reader.v2.SutoorV2Activity

/**
 * Full Settings screen in ReadEra's order (docs/READERA_TEARDOWN.md §2.6): General · Reading · Other, with sub-screens.
 * Account / Diamond / usage statistics are intentionally absent (no account, no ads, no tracking).
 */
@Composable
fun SettingsScreen(onBack: () -> Unit, initialPage: String = "root", onOpenTour: (() -> Unit)? = null) {
    val ctx = LocalContext.current
    val app = ctx.app
    val a by app.prefs.app.collectAsState()
    val r by app.prefs.reader.collectAsState()
    var page by rememberSaveable { mutableStateOf(initialPage) }
    var searchQuery by remember { mutableStateOf("") }
    var soundEnabled by remember { mutableStateOf(app.sutoor.reader.v2.SutoorSoundEngine.isEnabled(ctx)) }
    val c = Glass.colors
    val density = LocalDensity.current
    var topPad by remember { mutableStateOf(64.dp) }
    fun setA(f: (AppSettings) -> AppSettings) = app.prefs.setApp(f(app.prefs.app.value))
    fun setR(f: (ReaderSettings) -> ReaderSettings) = app.prefs.setReader(f(app.prefs.reader.value))
    BackHandler { if (page != "root" && page != initialPage) page = "root" else onBack() }

    val titles = mapOf(
        "root" to R.string.settings, "scan" to R.string.st_file_scan, "fullscreen" to R.string.st_fullscreen, "flip" to R.string.st_flipping,
        "tts" to R.string.st_tts, "apps" to R.string.st_apps, "colors" to R.string.st_color_modes, "language" to R.string.st_language,
        "theme" to R.string.app_theme, "about" to R.string.st_about,
    )
    GlassBackdrop {
        Column(Modifier.fillMaxSize().glassSource().verticalScroll(rememberScrollState()).padding(top = topPad + 8.dp, bottom = 40.dp).padding(horizontal = 16.dp)) { // v1.1: 8 dp grid
            when (page) {
                "root" -> {
                    val commAcc by CommunityStore.account.collectAsState()
                    val q = searchQuery.trim().lowercase()
                    fun matches(vararg keys: String): Boolean = q.isEmpty() || keys.any { it.lowercase().contains(q) }
                    GlassSearchField(searchQuery, { searchQuery = it }, "ابحث في كل إعدادات ومزايا سطور…", Modifier.fillMaxWidth().padding(bottom = 8.dp))
                    if (matches("جولة", "بداية", "صفقة", "صوت", "مؤثرات", "ثيم", "720", "احتفال", "إنجاز", "مجتمع", "جوجل", "دردشة")) {
                        GlassSectionTitle("الحساب والمجتمع · سطور v4.0")
                        Group {
                            if (matches("مجتمع", "جوجل", "حساب", "دردشة", "أصدقاء", "غرف")) {
                                NavRow(
                                    "حساب سطور ومجتمع القرّاء",
                                    commAcc?.let { "${it.displayName} · ${it.userId}" } ?: "تسجيل الدخول بحساب جوجل أو البريد، الأصدقاء، الغرف، وتبادل الكتب",
                                ) { ctx.startActivity(CommunityActivity.intent(ctx, 0)) }
                            }
                            if (matches("إشعار", "لافتة", "احتفال", "إنجاز", "720")) {
                                NavRow("الاحتفالات واللافتات الذكية (${app.sutoor.reader.v2.CelebrationsCatalog700.count} سيناريو)", "عرض لافتة إنجاز سياقية عشوائية من مكتبة الـ ${app.sutoor.reader.v2.CelebrationsCatalog700.count} سيناريو") {
                                    app.sutoor.reader.v2.SutoorSoundEngine.play(ctx, app.sutoor.reader.v2.SoundCue.MILESTONE)
                                    SmartBannersEngine.showRandomMilestone()
                                }
                            }
                            if (matches("صوت", "مؤثرات", "نغمة", "ترحيب")) {
                                GlassSwitchRow(
                                    "المؤثرات الصوتية الهادئة",
                                    soundEnabled,
                                    { on ->
                                        soundEnabled = on
                                        app.sutoor.reader.v2.SutoorSoundEngine.setEnabled(ctx, on)
                                        if (on) app.sutoor.reader.v2.SutoorSoundEngine.play(ctx, app.sutoor.reader.v2.SoundCue.WELCOME)
                                    },
                                    subtitle = "نغمة ترحيب لطيفة، صوت القفل، وإشعارات الإنجاز (تحترم الوضع الصامت)",
                                )
                            }
                            if (onOpenTour != null && matches("جولة", "بداية", "تحديث", "شرح", "صفقة")) {
                                NavRow("جولة سطور التفاعلية v4.0 ✨", "استعرض ثيمات صفقة الملكية والخطوط الـ 108 وقفل الروايات والذكاء الاصطناعي") {
                                    onOpenTour()
                                }
                            }
                        }
                    }
                    GlassSectionTitle(stringResource(R.string.st_general))
                    Group {
                        NavRow(stringResource(R.string.st_file_scan), scopeLabel(a.scanScope)) { page = "scan" }
                        NavRow(stringResource(R.string.app_theme), themeLabel(a.appTheme)) { page = "theme" }
                        GlassEffectsRow() // v1.1 «تأثيرات زجاجية»
                        NavRow(stringResource(R.string.e_settings_row), stringResource(R.string.e_settings_row_sub)) { ctx.startActivity(DesignActivity.intent(ctx)) } // [track-e]
                        GlassSwitchRow(stringResource(R.string.st_read_on_start), a.readOnStart, { v -> setA { it.copy(readOnStart = v) } }, subtitle = stringResource(R.string.st_read_on_start_sub))
                        NavRow(stringResource(R.string.st_fullscreen), fullscreenLabel(a.fullscreen)) { page = "fullscreen" }
                        GlassSwitchRow(stringResource(R.string.st_double_back), a.doubleBackExit, { v -> setA { it.copy(doubleBackExit = v) } }, subtitle = stringResource(if (a.doubleBackExit) R.string.st_double_back_on else R.string.st_double_back_off))
                    }
                    GlassSectionTitle(stringResource(R.string.st_reading))
                    Group {
                        NavRow(stringResource(R.string.st_flipping), null) { page = "flip" }
                        NavRow(stringResource(R.string.st_color_modes), ReaderThemes.byId(r.themeId).localizedName(LocalContext.current)) { page = "colors" } // [track-c]
                        NavRow(stringResource(R.string.st_tts), null) { page = "tts" }
                        androidx.compose.ui.platform.LocalContext.current.let { ctx -> NavRow(stringResource(R.string.d_open_hub), stringResource(R.string.d_open_hub_desc)) { ctx.startActivity(TrackDActivity.intent(ctx)) } } // [track-d]
                        NavRow(stringResource(R.string.st_apps), null) { page = "apps" }
                        GlassSwitchRow(stringResource(R.string.st_fullscreen_reading), a.fullscreen != "off", { v -> setA { it.copy(fullscreen = if (v) "reading" else "off") } })
                        GlassSwitchRow(stringResource(R.string.st_brightness_swipe), r.brightnessSwipe, { v -> setR { it.copy(brightnessSwipe = v) } }, subtitle = stringResource(R.string.st_brightness_swipe_sub))
                        GlassSwitchRow(stringResource(R.string.st_daynight_touch), r.dayNightByTouch, { v -> setR { it.copy(dayNightByTouch = v) } }, subtitle = stringResource(R.string.hint_daynight_body))
                        GlassSwitchRow(stringResource(R.string.st_bookmark_touch), r.bookmarkByTouch, { v -> setR { it.copy(bookmarkByTouch = v) } }, subtitle = stringResource(R.string.hint_bookmark_body))
                        GlassSwitchRow(stringResource(R.string.st_selection_ext), r.selectionExtended, { v -> setR { it.copy(selectionExtended = v) } }, subtitle = stringResource(if (r.selectionExtended) R.string.st_selection_ext_on else R.string.st_selection_ext_off))
                        GlassSwitchRow(stringResource(R.string.st_multidoc), a.multiDoc, { v -> setA { it.copy(multiDoc = v) } }, subtitle = stringResource(R.string.st_multidoc_sub))
                        GlassSwitchRow(stringResource(R.string.keep_screen_on), r.keepScreenOn, { v -> setR { it.copy(keepScreenOn = v) } })
                        GlassSwitchRow(stringResource(R.string.status_line), r.showClock, { v -> setR { it.copy(showClock = v) } })
                        GlassSwitchRow(
                            "وضع الحبر الإلكتروني السريع (E-Ink)",
                            a.appTheme == "eink_pure",
                            { on ->
                                setA { it.copy(appTheme = if (on) "eink_pure" else "teal") }
                                setR { it.copy(flipAnimation = !on) }
                            },
                            subtitle = "تباين حاد وإيقاف الحركات تلقائياً لشاشات القراءة المريحة",
                        )
                    }
                    GlassSectionTitle("أدوات القراءة والصيغ والدراسة المتقدمة")
                    Group {
                        NavRow("أدوات الصيغ المتخصصة (9 فئات · 65+ صيغة)", "أدوات مخصصة لكل صيغة: PDF، EPUB، مانجا، عروض، جداول، أكواد، وترجمات") {
                            ctx.startActivity(SutoorV2Activity.intent(ctx, 1))
                        }
                        NavRow("القراءة السريعة والدراسة", "القراءة البيونية المتصلة، مسرح RSVP، بطاقات SM-2، الاستشهاد الأكاديمي، كبسولة الزمن، والأصوات المحيطية") {
                            ctx.startActivity(SutoorV2Activity.intent(ctx, 0))
                        }
                        NavRow("الأمان والتشفير وفحص التلاعب", "تشفير AES-256-GCM، درع منع التصوير، بصمة SHA-256، وسجل الرقابة الذكية") {
                            ctx.startActivity(SutoorV2Activity.intent(ctx, 2))
                        }
                        NavRow("الإنجازات وحديقة القراءة", "أوسمة السلاسل ومراحل القراءة التراكمية") {
                            ctx.startActivity(SutoorV2Activity.intent(ctx, 3))
                        }
                        NavRow("تصدير ملاحظات Obsidian وNotion", "تصدير جميع اقتباساتك وملاحظاتك بصيغة Markdown مفتوحة") {
                            val anns = runCatching { app.repo.allAnnotations().filter { !it.text.isNullOrBlank() } }.getOrDefault(emptyList())
                            val md = buildString {
                                append("# ملاحظات واقتباسات سطور\n\n")
                                anns.forEach { an ->
                                    append("> ${an.text?.trim()}\n")
                                    if (!an.note.isNullOrBlank()) append("- ملاحظة: ${an.note}\n")
                                    append("\n")
                                }
                            }
                            TextActions.share(ctx, md.ifBlank { "# لا توجد اقتباسات بعد في سطور" })
                        }
                        NavRow("دليل مزايا وتطويرات سطور (150 ميزة)", "بحث وتشغيل سريع لجميع أدوات التطبيق وميزات كل صيغة") {
                            ctx.startActivity(SutoorV2Activity.intent(ctx, 4))
                        }
                    }
                    GlassSectionTitle(stringResource(R.string.st_other))
                    Group {
                        NavRow(stringResource(R.string.a_hub_title), null) { ctx.startActivity(TrackAActivity.intent(ctx)) } // [track-a]
                        NavRow(stringResource(R.string.a_backup), null) { ctx.startActivity(TrackAActivity.intent(ctx, "backup")) } // [track-a]
                        NavRow(stringResource(R.string.a_privacy), null) { ctx.startActivity(TrackAActivity.intent(ctx, "privacy")) } // [track-a]
                        NavRow(stringResource(R.string.st_language), languageLabel(a.language)) { page = "language" }
                        NavRow(stringResource(R.string.st_about), "${BuildConfig.VERSION_NAME}") { page = "about" }
                        RemoteSettingsRows() // [track-f] anonymous metrics opt-in + id reset
                    }
                }
                "scan" -> {
                    Group {
                        Text(stringResource(R.string.st_scan_scope), style = Glass.type.headline, color = c.text)
                        listOf("everywhere", "downloads", "folders").forEach { k -> RadioRow(scopeLabel(k), a.scanScope == k) { setA { it.copy(scanScope = k) } } }
                    }
                    Group {
                        GlassSwitchRow(stringResource(R.string.st_autoscan), a.autoScan, { v -> setA { it.copy(autoScan = v) } })
                        GlassSwitchRow(stringResource(R.string.st_hidden_files), a.hiddenFiles, { v -> setA { it.copy(hiddenFiles = v) } })
                        Text(stringResource(R.string.st_txt_discovery), style = Glass.type.headline, color = c.text, modifier = Modifier.padding(top = 6.dp))
                        listOf("enabled" to R.string.txt_enabled, "downloads" to R.string.txt_downloads, "disabled" to R.string.txt_disabled).forEach { (k, l) -> RadioRow(stringResource(l), a.txtDiscovery == k) { setA { it.copy(txtDiscovery = k) } } }
                    }
                    var folders by remember { mutableStateOf(app.prefs.folders().toList()) }
                    Group {
                        Text(stringResource(R.string.st_added_folders), style = Glass.type.headline, color = c.text)
                        if (folders.isEmpty()) Text(stringResource(R.string.none), style = Glass.type.footnote, color = c.textSecondary)
                        folders.forEach { f -> RemovableRow(android.net.Uri.decode(f.substringAfterLast('/'))) { app.prefs.removeFolder(f); folders = app.prefs.folders().toList() } }
                    }
                    var excluded by remember { mutableStateOf(app.prefs.excluded().toList()) }
                    var add by remember { mutableStateOf(false) }
                    Group {
                        Text(stringResource(R.string.st_excluded), style = Glass.type.headline, color = c.text)
                        Text(stringResource(R.string.st_excluded_sub), style = Glass.type.footnote, color = c.textSecondary)
                        if (excluded.isEmpty()) Text(stringResource(R.string.none), style = Glass.type.footnote, color = c.textSecondary)
                        excluded.forEach { e -> RemovableRow(e) { app.prefs.removeExcluded(e); excluded = app.prefs.excluded().toList() } }
                        GlassTextAction(stringResource(R.string.st_add_excluded), { add = true })
                    }
                    if (add) TextInputDialog(stringResource(R.string.st_add_excluded), "/storage/emulated/0/", { add = false }) { p -> if (p.isNotBlank()) { app.prefs.addExcluded(p.trimEnd('/')); excluded = app.prefs.excluded().toList() } }
                    Spacer(Modifier.height(10.dp))
                    GlassButton(onClick = { app.rescan() }, modifier = Modifier.fillMaxWidth(), prominent = true) { Text(stringResource(R.string.m_start_scan)) }
                }
                "theme" -> {
                    GlassSectionTitle("ثيمات صفقة الملكية الفاخرة (v4.0)")
                    Group {
                        listOf(
                            "safqa_obsidian" to "صفقة الملكي داكن (سبج وذهب)",
                            "safqa_sand" to "صفقة الرملي فاتح (دافئ فاخر)",
                            "safqa_pharaonic" to "صفقة فرعوني ملكي",
                            "safqa_andalusian" to "صفقة زمرد أندلسي",
                        ).forEach { (k, label) -> RadioRow(label, a.appTheme == k) { setA { it.copy(appTheme = k, dynamicColor = false) } } }
                    }
                    GlassSectionTitle("الثيمات الكلاسيكية")
                    Group {
                        listOf("paper" to R.string.theme_paper, "teal" to R.string.theme_teal, "classic" to R.string.theme_classic, "system" to R.string.theme_system, "light" to R.string.theme_light, "dark" to R.string.theme_dark)
                            .forEach { (k, l) -> RadioRow(stringResource(l), a.appTheme == k) { setA { it.copy(appTheme = k) } } }
                    }
                    Group {
                        if (a.appTheme == "teal" || a.appTheme == "classic") {
                            Text(stringResource(R.string.accent_color), style = Glass.type.headline, color = c.text)
                            GlassSegmented(listOf("ReadEra #FFC107", "Sutoor #E09F3E"), if (a.accent == "brand") 1 else 0, { i -> setA { it.copy(accent = if (i == 1) "brand" else "amber") } })
                        } else if (Build.VERSION.SDK_INT >= 31) GlassSwitchRow(stringResource(R.string.dynamic_color), a.dynamicColor, { v -> setA { it.copy(dynamicColor = v) } })
                        else Text(stringResource(R.string.theme_note), style = Glass.type.footnote, color = c.textSecondary)
                    }
                }
                "fullscreen" -> Group {
                    listOf("off" to R.string.fs_off, "reading" to R.string.fs_reading, "reading_library" to R.string.fs_reading_library).forEach { (k, l) -> RadioRow(stringResource(l), a.fullscreen == k) { setA { it.copy(fullscreen = k) } } }
                }
                "flip" -> {
                    GlassSectionTitle(stringResource(R.string.st_flip_all))
                    Group {
                        GlassSwitchRow(stringResource(R.string.st_flip_anim), r.flipAnimation, { v -> setR { it.copy(flipAnimation = v) } })
                        GlassSwitchRow(stringResource(R.string.volume_keys), r.volumeKeys, { v -> setR { it.copy(volumeKeys = v) } })
                    }
                    GlassSectionTitle(stringResource(R.string.flip_horizontal))
                    Group {
                        Text(stringResource(R.string.st_indicator), style = Glass.type.headline, color = c.text)
                        indicatorOptions().forEach { (k, l) -> RadioRow(l, r.indicatorHor == k) { setR { it.copy(indicatorHor = k) } } }
                        GlassSwitchRow(stringResource(R.string.st_flip_touch), r.flipByTouchHor, { v -> setR { it.copy(flipByTouchHor = v) } })
                    }
                    GlassSectionTitle(stringResource(R.string.flip_vertical))
                    Group {
                        Text(stringResource(R.string.st_indicator), style = Glass.type.headline, color = c.text)
                        indicatorOptions().forEach { (k, l) -> RadioRow(l, r.indicatorVer == k) { setR { it.copy(indicatorVer = k) } } }
                        GlassSwitchRow(stringResource(R.string.st_flip_touch), r.flipByTouchVer, { v -> setR { it.copy(flipByTouchVer = v) } })
                    }
                }
                "colors" -> {
                    GlassSectionTitle(stringResource(R.string.settings_reflowable))
                    ColorModesPreview(r.themeId) { id -> setR { it.copy(themeId = id, themePrev = it.themeId) } }
                    GlassSectionTitle(stringResource(R.string.settings_fixed))
                    ColorModesPreview(r.pdfThemeId, readEraOnly = true) { id -> setR { it.copy(pdfThemeId = id, pdfThemePrev = it.pdfThemeId) } }
                    Group { GlassSwitchRow(stringResource(R.string.pdf_invert), r.pdfInvertImages, { v -> setR { it.copy(pdfInvertImages = v) } }) }
                }
                "tts" -> {
                    Group {
                        Text(stringResource(R.string.tts_rate) + ": " + "%.2fx".format(r.ttsRate), style = Glass.type.headline, color = c.text)
                        GlassSlider(((r.ttsRate - 0.25f) / 3.75f).coerceIn(0f, 1f), { v -> setR { it.copy(ttsRate = (0.25f + v * 3.75f).let { x -> Math.round(x * 20) / 20f }) } })
                        Text(stringResource(R.string.tts_pitch) + ": " + "%.2f".format(r.ttsPitch), style = Glass.type.headline, color = c.text)
                        GlassSlider(((r.ttsPitch - 0.5f) / 1.5f).coerceIn(0f, 1f), { v -> setR { it.copy(ttsPitch = (0.5f + v * 1.5f).let { x -> Math.round(x * 20) / 20f }) } })
                        GlassSwitchRow(stringResource(R.string.tts_skip_headers), r.ttsSkipHeaders, { v -> setR { it.copy(ttsSkipHeaders = v) } })
                    }
                    Group {
                        Text(stringResource(R.string.tts_timer), style = Glass.type.headline, color = c.text)
                        SleepTimer.options.forEach { m -> RadioRow(if (m == 0) stringResource(R.string.timer_off) else androidx.compose.ui.res.pluralStringResource(R.plurals.c_minutes, m, m) /* [track-c] plural */, r.ttsTimerMin == m) { setR { it.copy(ttsTimerMin = m) } } }
                    }
                    GlassButton(onClick = { TextActions.start(ctx, Intent("com.android.settings.TTS_SETTINGS")) }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.tts_system_settings)) }
                    Text(stringResource(R.string.tts_note), style = Glass.type.footnote, color = c.textSecondary, modifier = Modifier.padding(top = 8.dp))
                }
                "apps" -> {
                    val apps = remember { TextActions.processTextApps(ctx) }
                    GlassSectionTitle(stringResource(R.string.translate))
                    Group {
                        RadioRow(stringResource(R.string.ask_every_time), a.translatorPkg.isBlank()) { setA { it.copy(translatorPkg = "") } }
                        apps.forEach { (p, l) -> RadioRow(l, a.translatorPkg == p) { setA { it.copy(translatorPkg = p) } } }
                    }
                    GlassSectionTitle(stringResource(R.string.dictionary))
                    Group {
                        RadioRow(stringResource(R.string.ask_every_time), a.dictionaryPkg.isBlank()) { setA { it.copy(dictionaryPkg = "") } }
                        apps.forEach { (p, l) -> RadioRow(l, a.dictionaryPkg == p) { setA { it.copy(dictionaryPkg = p) } } }
                    }
                    GlassSectionTitle(stringResource(R.string.web_search))
                    Group { listOf("google" to "Google", "duckduckgo" to "DuckDuckGo", "wikipedia" to "Wikipedia", "bing" to "Bing").forEach { (k, l) -> RadioRow(l, a.webEngine == k) { setA { it.copy(webEngine = k) } } } }
                }
                // [track-c] 17 UI languages + Automatic (native names), digits, calendar
                "language" -> LanguagePage(a.language, { k -> setA { it.copy(language = k) }; UiLanguages.apply(k) })
                "about" -> Group {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TappableLogo { Emoji3D(E3.Books, 48.dp) }; Spacer(Modifier.width(12.dp)) // [track-e] 7 taps → open-source thanks (#151)
                        Column {
                            Text(stringResource(R.string.app_name) + " · Sutoor", style = Glass.type.title3, color = c.text)
                            Text(stringResource(R.string.version_x, BuildConfig.VERSION_NAME), style = Glass.type.footnote, color = c.textSecondary)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.about_privacy), style = Glass.type.subhead, color = c.text)
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.open_source_licenses), style = Glass.type.headline, color = c.text)
                    LicencesList() // [integrator] full list incl. 1.0 deps + Tanzil (CC BY 3.0)
                }
            }
        }
        GlassToolbar(Modifier.align(Alignment.TopCenter).onSizeChanged { topPad = with(density) { it.height.toDp() } }) {
            GlassToolbarRow(
                navigation = { GlassBarIcon(onClick = { if (page != "root" && page != initialPage) page = "root" else onBack() }, contentDescription = stringResource(R.string.back)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = c.text) } },
                title = { Text(stringResource(titles[page] ?: R.string.settings), color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            )
        }
    }
}


@Composable fun isArabic(): Boolean = LocalContext.current.resources.configuration.locales[0].language == "ar"

@Composable
private fun Group(content: @Composable ColumnScope.() -> Unit) {
    GlassCard(Modifier.fillMaxWidth().padding(vertical = 4.dp), elevation = 2.dp, shape = RoundedCornerShape(16.dp), padding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), content = content)
}

/**
 * v1.1 «تأثيرات زجاجية»: Auto (by device tier) / On / Off, wired to [GlassEffects.setMode]. With the default Paper & Ink
 * theme, glass surfaces appear only when this is On; the reading page is never blurred whatever the choice.
 */
@Composable
private fun GlassEffectsRow() {
    val ctx = LocalContext.current
    val c = Glass.colors
    val modes = listOf(GlassEffectsMode.AUTO, GlassEffectsMode.ON, GlassEffectsMode.OFF)
    Column(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(vertical = 8.dp)) {
        Text(stringResource(R.string.glass_effects), style = Glass.type.body, color = c.text)
        Text(stringResource(R.string.glass_effects_sub), style = Glass.type.footnote, color = c.textSecondary)
        Spacer(Modifier.height(8.dp))
        GlassSegmented(listOf(stringResource(R.string.glass_auto), stringResource(R.string.glass_on), stringResource(R.string.glass_off)),
            modes.indexOf(GlassEffects.mode).coerceAtLeast(0), { i -> GlassEffects.setMode(ctx, modes[i]) })
    }
}

@Composable
private fun NavRow(label: String, value: String?, onClick: () -> Unit) {
    val c = Glass.colors
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) { // v1.1: 48 dp target
        Column(Modifier.weight(1f)) {
            Text(label, style = Glass.type.body, color = c.text)
            value?.let { Text(it, style = Glass.type.footnote, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = c.textSecondary)
    }
}

@Composable
private fun RemovableRow(text: String, onRemove: () -> Unit) {
    val c = Glass.colors
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = Glass.type.subhead, color = c.text, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
        GlassBarIcon(onClick = onRemove, contentDescription = stringResource(R.string.remove)) { Icon(Icons.Default.Close, null, tint = c.textSecondary) }
    }
}

@Composable fun scopeLabel(k: String) = stringResource(when (k) { "downloads" -> R.string.scope_downloads; "folders" -> R.string.scope_folders; else -> R.string.scope_everywhere })
@Composable fun fullscreenLabel(k: String) = stringResource(when (k) { "off" -> R.string.fs_off; "reading_library" -> R.string.fs_reading_library; else -> R.string.fs_reading })
@Composable fun languageLabel(k: String) = UiLanguages.byTag(k.takeIf { it != "auto" })?.native ?: stringResource(R.string.lang_auto) // [track-c]
@Composable fun themeLabel(k: String) = when (k) {
    "safqa_obsidian" -> "صفقة الملكي داكن"
    "safqa_sand" -> "صفقة الرملي فاتح"
    "safqa_pharaonic" -> "صفقة فرعوني ملكي"
    "safqa_andalusian" -> "صفقة زمرد أندلسي"
    else -> stringResource(when (k) { "paper" -> R.string.theme_paper; "classic" -> R.string.theme_classic; "system" -> R.string.theme_system; "light" -> R.string.theme_light; "dark" -> R.string.theme_dark; else -> R.string.theme_teal })
}
@Composable fun indicatorOptions() = listOf(
    "dot_line" to stringResource(R.string.ind_dot_line), "page" to stringResource(R.string.ind_page),
    "percent" to stringResource(R.string.ind_percent), "none" to stringResource(R.string.ind_none),
)

/** Colour-mode picker as little pages (ReadEra's 7 first, then Sutoor's extras). */
@Composable
fun ColorModesPreview(selected: String, readEraOnly: Boolean = false, onPick: (String) -> Unit) {
    val ar = isArabic()
    val list = if (readEraOnly) ReaderThemes.readEra else ReaderThemes.all
    val c = Glass.colors
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        list.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { t ->
                    val on = t.id == selected
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(Color(t.bg))
                            .border(if (on) 3.dp else 1.dp, if (on) c.accent else Color.White.copy(alpha = 0.15f), RoundedCornerShape(10.dp))
                            .clickable { onPick(t.id) }.padding(10.dp),
                    ) {
                        Text(t.localizedName(LocalContext.current) /* [track-c] */, color = Color(t.fg), fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(if (ar) "كان يا ما كان في قديم الزمان…" else "Once upon a time…", color = Color(t.fg), fontSize = 11.sp, lineHeight = 15.sp, maxLines = 2)
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}
