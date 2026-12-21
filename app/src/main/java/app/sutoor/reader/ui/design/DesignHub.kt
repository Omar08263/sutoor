package app.sutoor.reader.ui.design

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.sutoor.reader.R
import app.sutoor.reader.app
import app.sutoor.reader.modes.ModesPage
import app.sutoor.reader.surprises.SurprisesPage
import app.sutoor.reader.ui.glass.*

/** Track E hub: themes (#135/#138/#149), custom theme (#137), icons (#139), motion & haptics (#141/#142), modes (§4), surprises (§7). */
@Composable
fun DesignHub(initialPage: String, onBack: () -> Unit) {
    val c = Glass.colors
    val density = LocalDensity.current
    var page by rememberSaveable { mutableStateOf(initialPage) }
    var topPad by remember { mutableStateOf(64.dp) }
    val back = { if (page != "root" && page != initialPage) page = "root" else onBack() }
    BackHandler(enabled = page != "root" && page != initialPage) { page = "root" }
    val titles = mapOf(
        "root" to R.string.e_hub_title, "themes" to R.string.e_page_themes, "custom" to R.string.e_page_custom, "icons" to R.string.e_page_icons,
        "motion" to R.string.e_page_motion, "modes" to R.string.e_page_modes, "surprises" to R.string.e_page_surprises,
    )
    GlassBackdrop {
        Column(Modifier.fillMaxSize().glassSource().verticalScroll(rememberScrollState()).padding(top = topPad + 8.dp, bottom = 40.dp).navigationBarsPadding().padding(horizontal = 14.dp)) {
            when (page) {
                "themes" -> ThemesPage(onCustom = { page = "custom" })
                "custom" -> CustomThemePage()
                "icons" -> IconsPage()
                "motion" -> MotionPage()
                "modes" -> ModesPage()
                "surprises" -> SurprisesPage()
                else -> HubRoot { page = it }
            }
        }
        GlassToolbar(Modifier.align(Alignment.TopCenter).onSizeChanged { topPad = with(density) { it.height.toDp() } }) {
            GlassToolbarRow(
                navigation = { GlassBarIcon(onClick = back, contentDescription = stringResource(R.string.e_back)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = c.text) } },
                title = { Text(stringResource(titles[page] ?: R.string.e_hub_title), color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            )
        }
    }
}

@Composable
private fun HubRoot(go: (String) -> Unit) {
    val ctx = LocalContext.current
    val app by ctx.app.prefs.app.collectAsState()
    val current = AppThemes.byIdOrNull(app.appTheme)
    // hero: the current theme as a large preview
    current?.let { ThemeHero(it) }
    Spacer(Modifier.height(10.dp))
    HubRow(E3.ArtistPalette, R.string.e_page_themes, current?.let { themeName(it) }) { go("themes") }
    HubRow(E3.Pencil, R.string.e_page_custom, stringResource(R.string.e_custom_sub)) { go("custom") }
    HubRow(E3.MobilePhone, R.string.e_page_icons, iconName(AppIcons.byId(DesignPrefs.get(ctx).value.appIcon))) { go("icons") }
    HubRow(E3.Sparkles, R.string.e_page_motion, stringResource(R.string.e_motion_sub)) { go("motion") }
    HubRow(E3.Bullseye, R.string.e_page_modes, stringResource(R.string.e_modes_sub)) { go("modes") }
    HubRow(E3.Gift, R.string.e_page_surprises, stringResource(R.string.e_sp_master_sub)) { go("surprises") }
}

@Composable
private fun HubRow(emoji: E3, title: Int, subtitle: String?, onClick: () -> Unit) {
    GlassListRow(stringResource(title), Modifier.padding(vertical = 4.dp), subtitle = subtitle, emoji = emoji, onClick = onClick,
        trailing = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = Glass.colors.textSecondary) })
}

@Composable
fun DesignGroup(title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    title?.let { GlassSectionTitle(it) }
    GlassCard(Modifier.fillMaxWidth().padding(vertical = 4.dp), elevation = 2.dp, shape = RoundedCornerShape(18.dp), padding = PaddingValues(horizontal = 14.dp, vertical = 10.dp), content = content)
}

// ------------------------------------------------------------------------------------------------ theme previews

/** A miniature phone screen rendered with a theme's own colours: mesh, a glass card with two text lines, an accent pill. */
@Composable
fun ThemeSwatch(spec: AppThemeSpec, selected: Boolean, modifier: Modifier = Modifier, height: Dp = 112.dp, onClick: () -> Unit) {
    val built = remember(spec.id, spec.bg) { ThemeFactory.build(spec) }
    val g = built.glass
    val ring = Glass.colors.accent
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.fillMaxWidth().height(height)
                .shadow(if (selected) 10.dp else 4.dp, RoundedCornerShape(18.dp), clip = false)
                .clip(RoundedCornerShape(18.dp))
                .then(if (selected) Modifier.border(2.5.dp, ring, RoundedCornerShape(18.dp)) else Modifier.border(0.6.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(18.dp)))
                .clickable(onClick = onClick),
        ) {
            Canvas(Modifier.fillMaxSize()) { drawMesh(g, 0.35f) }
            // top bar
            Box(Modifier.fillMaxWidth().height(16.dp).background(g.bar))
            // glass card
            Column(
                Modifier.align(Alignment.Center).fillMaxWidth(0.78f).clip(RoundedCornerShape(10.dp)).background(g.tint)
                    .border(0.6.dp, g.rimLight.copy(alpha = 0.6f), RoundedCornerShape(10.dp)).padding(7.dp),
            ) {
                Box(Modifier.fillMaxWidth(0.85f).height(5.dp).clip(RoundedCornerShape(3.dp)).background(g.text.copy(alpha = 0.85f)))
                Spacer(Modifier.height(4.dp))
                Box(Modifier.fillMaxWidth(0.6f).height(4.dp).clip(RoundedCornerShape(3.dp)).background(g.textSecondary))
                Spacer(Modifier.height(6.dp))
                Box(Modifier.width(26.dp).height(8.dp).clip(RoundedCornerShape(4.dp)).background(g.accent))
            }
            // floating tab pill
            Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 7.dp).width(46.dp).height(10.dp).clip(RoundedCornerShape(5.dp)).background(g.bar))
            if (selected) Box(Modifier.align(Alignment.TopStart).padding(5.dp).size(18.dp).clip(CircleShape).background(ring), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Check, null, Modifier.size(12.dp), tint = Glass.colors.onAccent)
            }
        }
        Spacer(Modifier.height(5.dp))
        Text(themeName(spec), style = Glass.type.footnote, color = Glass.colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

@Composable
private fun ThemeHero(spec: AppThemeSpec) {
    val g = remember(spec.id) { ThemeFactory.build(spec).glass }
    Box(Modifier.fillMaxWidth().height(150.dp).shadow(12.dp, RoundedCornerShape(24.dp)).clip(RoundedCornerShape(24.dp))) {
        Canvas(Modifier.fillMaxSize()) { drawMesh(g, 0.5f) }
        Column(Modifier.align(Alignment.BottomStart).padding(16.dp)) {
            Text(themeName(spec), style = Glass.type.title2, color = g.text)
            Text(stringResource(if (spec.isPlus) R.string.e_section_plus else R.string.e_section_free), style = Glass.type.footnote, color = g.textSecondary)
        }
        Box(Modifier.align(Alignment.TopEnd).padding(16.dp).size(34.dp).clip(CircleShape).background(g.accent))
    }
}

@Composable
fun ThemesPage(onCustom: () -> Unit) {
    val ctx = LocalContext.current
    val prefs = ctx.app.prefs
    val app by prefs.app.collectAsState()
    val design = remember { DesignPrefs.get(ctx) }
    val d by design.state.collectAsState()
    fun pick(spec: AppThemeSpec) {
        prefs.setApp(app.copy(appTheme = spec.id, dynamicColor = spec.kind == ThemeKind.DYNAMIC))
        SutoorHaptics.perform(ctx, HapticEvent.TOGGLE)
    }
    GlassSectionTitle(if (LocalContext.current.resources.configuration.locales[0].language == "ar") "ثيمات صفقة الملكية الفاخرة (v4.0)" else "Safqa Luxury Collection (v4.0)")
    SwatchGrid(AppThemes.safqaV4, app.appTheme) { pick(it) }
    GlassSectionTitle(stringResource(R.string.e_section_free))
    SwatchGrid(AppThemes.free, app.appTheme) { pick(it) }
    GlassSectionTitle(stringResource(R.string.e_section_plus))
    SwatchGrid(AppThemes.plus, app.appTheme) { pick(it) }
    GlassSectionTitle(if (LocalContext.current.resources.configuration.locales[0].language == "ar") "ثيمات إضافية" else "Additional Themes")
    SwatchGrid(AppThemes.luxuryV2, app.appTheme) { pick(it) }
    GlassSectionTitle(if (LocalContext.current.resources.configuration.locales[0].language == "ar") "ثيمات سطور v3.0 المتكاملة" else "Sutoor v3.0 Signature Themes")
    SwatchGrid(AppThemes.signatureV3, app.appTheme) { pick(it) }
    DesignGroup(stringResource(R.string.e_accent)) {
        Row(Modifier.fillMaxWidth().horizontalScrollCompat(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AccentDot(null, d.accent == Accents.AUTO) { design.update { it.copy(accent = Accents.AUTO) } }
            Accents.all.forEach { a -> AccentDot(a, d.accent == a.id) { design.update { s -> s.copy(accent = a.id) } } }
        }
        Text(Accents.byIdOrNull(d.accent)?.let { accentName(it) } ?: stringResource(R.string.e_accent_auto), style = Glass.type.footnote, color = Glass.colors.textSecondary, modifier = Modifier.padding(top = 6.dp))
    }
    DesignGroup {
        GlassSwitchRow(stringResource(R.string.e_material_you), app.dynamicColor, { prefs.setApp(app.copy(dynamicColor = it)) })
        GlassSwitchRow(stringResource(R.string.e_reduce_transparency), d.reduceTransparency, { v -> design.update { it.copy(reduceTransparency = v) } }, subtitle = stringResource(R.string.e_reduce_transparency_sub))
        GlassSwitchRow(stringResource(R.string.e_seasonal_switch), d.seasonal, { v -> design.update { it.copy(seasonal = v) } }, subtitle = stringResource(R.string.e_seasonal_sub))
    }
    GlassSectionTitle(stringResource(R.string.e_section_seasonal))
    SwatchGrid(AppThemes.seasonal + AppThemes.celebration, app.appTheme, preview = true) { }
    Spacer(Modifier.height(8.dp))
    GlassButton(onClick = onCustom, modifier = Modifier.fillMaxWidth(), prominent = true) {
        Text(stringResource(R.string.e_page_custom), style = Glass.type.headline)
    }
}

@Composable
private fun Modifier.horizontalScrollCompat(): Modifier = this.then(Modifier.horizontalScroll(rememberScrollState()))

@Composable
private fun SwatchGrid(list: List<AppThemeSpec>, selected: String, preview: Boolean = false, onPick: (AppThemeSpec) -> Unit) {
    list.chunked(3).forEach { row ->
        Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            row.forEach { spec ->
                ThemeSwatch(spec, selected = !preview && spec.id == selected, modifier = Modifier.weight(1f), height = if (preview) 84.dp else 112.dp) { onPick(spec) }
            }
            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun AccentDot(a: AccentSpec?, selected: Boolean, onClick: () -> Unit) {
    val c = Glass.colors
    val col = a?.let { Color(it.color) }
    Box(
        Modifier.size(36.dp).shadow(if (selected) 6.dp else 2.dp, CircleShape).clip(CircleShape)
            .background(col?.let { Brush.linearGradient(listOf(it, it.copy(alpha = 0.8f))) } ?: Brush.sweepGradient(Accents.all.map { Color(it.color) } + Color(Accents.all.first().color)))
            .border(if (selected) 3.dp else 0.8.dp, if (selected) c.text else Color.White.copy(alpha = 0.3f), CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { if (selected) Icon(Icons.Default.Check, null, Modifier.size(16.dp), tint = Color.White) }
}

// ------------------------------------------------------------------------------------------------ icons

@Composable
fun IconsPage() {
    val ctx = LocalContext.current
    val design = remember { DesignPrefs.get(ctx) }
    val d by design.state.collectAsState()
    Text(stringResource(R.string.e_icon_note), style = Glass.type.footnote, color = Glass.colors.textSecondary, modifier = Modifier.padding(vertical = 6.dp))
    AppIcons.all.chunked(3).forEach { row ->
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            row.forEach { spec ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    IconPreview(spec, d.appIcon == spec.id) { AppIcons.apply(ctx, spec.id) }
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(iconName(spec), style = Glass.type.footnote, color = Glass.colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun IconPreview(spec: AppIconSpec, selected: Boolean, onClick: () -> Unit) {
    val c = Glass.colors
    val shape = RoundedCornerShape(22.dp)
    Box(
        Modifier.size(76.dp).shadow(if (selected) 12.dp else 5.dp, shape).clip(shape)
            .then(if (spec.bgRes != 0) Modifier else Modifier.background(Color(spec.bgColor)))
            .border(if (selected) 3.dp else 0.6.dp, if (selected) c.accent else Color.White.copy(alpha = 0.2f), shape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (spec.bgRes != 0) Image(painterResource(spec.bgRes), null, Modifier.fillMaxSize())
        Image(painterResource(spec.fgRes), iconName(spec), Modifier.fillMaxSize().scaleCompat(1.5f))
    }
}

private fun Modifier.scaleCompat(s: Float) = this.graphicsLayer { scaleX = s; scaleY = s }

// ------------------------------------------------------------------------------------------------ motion & haptics

@Composable
fun MotionPage() {
    val ctx = LocalContext.current
    val design = remember { DesignPrefs.get(ctx) }
    val d by design.state.collectAsState()
    DesignGroup(stringResource(R.string.e_motion_pageturn)) {
        val styles = PageTurnStyle.entries
        GlassSegmented(styles.map { stringResource(turnName(it)) }, styles.indexOf(PageTurnStyle.of(d.pageTurn)), { i ->
            val st = styles[i]
            design.update { it.copy(pageTurn = st.id) }
        })
        Text(stringResource(R.string.e_motion_pageturn_sub), style = Glass.type.footnote, color = Glass.colors.textSecondary, modifier = Modifier.padding(top = 6.dp))
    }
    DesignGroup {
        GlassSwitchRow(stringResource(R.string.e_motion_reduce), d.reduceMotion, { v -> design.update { it.copy(reduceMotion = v) } }, subtitle = stringResource(R.string.e_motion_reduce_sub))
        GlassSwitchRow(stringResource(R.string.e_motion_rim), d.rimTilt, { v -> design.update { it.copy(rimTilt = v) } })
        GlassSwitchRow(stringResource(R.string.e_motion_cover), d.coverTint, { v -> design.update { it.copy(coverTint = v) } })
    }
    DesignGroup {
        GlassSwitchRow(stringResource(R.string.e_motion_haptics), d.haptics, { v -> design.update { it.copy(haptics = v) }; if (v) SutoorHaptics.perform(ctx, HapticEvent.SUCCESS) }, subtitle = stringResource(R.string.e_motion_haptics_sub))
        GlassSwitchRow(stringResource(R.string.e_motion_haptic_page), d.hapticPageTurn, { v -> design.update { it.copy(hapticPageTurn = v) } }, enabled = d.haptics)
    }
}

private fun turnName(s: PageTurnStyle) = when (s) {
    PageTurnStyle.SLIDE -> R.string.e_turn_slide; PageTurnStyle.FADE -> R.string.e_turn_fade
    PageTurnStyle.CURL -> R.string.e_turn_curl; PageTurnStyle.NONE -> R.string.e_turn_none
}

// ------------------------------------------------------------------------------------------------ names

@Composable fun themeName(spec: AppThemeSpec): String =
    if (spec.kind == ThemeKind.CUSTOM || spec.number >= 25) spec.name(LocalContext.current.resources.configuration.locales[0].language == "ar")
    else stringResource(DesignStrings.theme(spec.id))
@Composable fun accentName(a: AccentSpec): String = stringResource(DesignStrings.accent(a.id))
@Composable fun iconName(i: AppIconSpec): String = stringResource(DesignStrings.icon(i.id))
