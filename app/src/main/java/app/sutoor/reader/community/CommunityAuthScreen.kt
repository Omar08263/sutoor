package app.sutoor.reader.community

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.sutoor.reader.ui.glass.*
import kotlinx.coroutines.launch

/**
 * Realistic, calm, two-column split-card Google + Email Sign-In & Registration screen
 * modeled after modern clean Arabic SaaS authentication flows with mandatory Community Safety Charter consent.
 */
@Composable
fun CommunityAuthScreen(
    pickedGoogleEmail: String?,
    onLaunchGooglePicker: () -> Unit,
    onAuthenticated: () -> Unit,
    onBack: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val c = Glass.colors
    val wide = LocalConfiguration.current.screenWidthDp >= 680

    var isSignUp by remember { mutableStateOf(false) }
    var email by remember(pickedGoogleEmail) { mutableStateOf(pickedGoogleEmail ?: "") }
    var password by remember { mutableStateOf("") }
    var displayName by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var rememberMe by remember { mutableStateOf(true) }
    var charterAccepted by remember { mutableStateOf(false) }
    var charterDialog by remember { mutableStateOf(false) }
    var googleManualDialog by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    val cardBg = if (c.dark) c.tintStrong else Color(0xFFFFFDF9)
    val accentWarm = if (c.dark) c.accent else Color(0xFFD96B27)
    val softSurface = if (c.dark) c.tintThin else Color(0xFFF5EFE3)

    GlassBackdrop {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                GlassBarIcon(onClick = onBack, contentDescription = "رجوع") {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = c.text)
                }
                Spacer(Modifier.width(6.dp))
                Text("الحساب ومجتمع سطور", style = Glass.type.headline, color = c.text)
            }

            Spacer(Modifier.height(12.dp))

            val valueCard: @Composable (Modifier) -> Unit = { mod ->
                Column(
                    mod
                        .shadow(6.dp, RoundedCornerShape(24.dp))
                        .clip(RoundedCornerShape(24.dp))
                        .background(
                            Brush.linearGradient(
                                if (c.dark) listOf(c.meshA.copy(alpha = 0.72f), c.tintStrong)
                                else listOf(Color(0xFFF9F1E1), Color(0xFFF3E6CE)),
                            ),
                        )
                        .border(0.8.dp, c.separator, RoundedCornerShape(24.dp))
                        .padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(accentWarm.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Outlined.MenuBook, null, tint = accentWarm, modifier = Modifier.size(24.dp))
                        }
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text("سطور · Sutoor", style = Glass.type.headline, color = c.text, fontWeight = FontWeight.Bold)
                            Text("مكتبتك الذكية ومجتمع القرّاء الآمن", style = Glass.type.caption, color = c.textSecondary)
                        }
                    }

                    Spacer(Modifier.height(4.dp))
                    Text("حسابك يفتح لك كل مميزات مجتمع سطور.", style = Glass.type.title2, color = c.text, fontWeight = FontWeight.Bold)

                    val perks = listOf(
                        "معرّف قارئ فريد (STR-ID) وملف شخصي بصورة وغلاف وحالات يومية",
                        "أصدقاء متصلون، غرف نقاش أدبية، ومحادثات مشفّرة AES-256-GCM",
                        "إرسال الكتب والاقتباسات والوسائط مباشرة إلى مكتبة أصدقائك عبر السيرفر",
                        "درع حماية تلقائي بلا إنترنت لمنع أي محتوى مسيء أو غير لائق فوراً",
                    )
                    perks.forEach { perk ->
                        Row(verticalAlignment = Alignment.Top) {
                            Icon(Icons.Filled.CheckCircle, null, tint = Color(0xFF2E7D6B), modifier = Modifier.size(18.dp).padding(top = 2.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(perk, style = Glass.type.subhead, color = c.text)
                        }
                    }

                    Spacer(Modifier.height(6.dp))
                    // Realistic notification preview card (just like the reference design)
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(cardBg.copy(alpha = 0.88f))
                            .border(0.8.dp, c.separator, RoundedCornerShape(16.dp))
                            .padding(14.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.Notifications, null, tint = accentWarm, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("مثال الإشعار الذكي", style = Glass.type.caption, color = accentWarm, fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "أرسل لك أحمد كتاب «مقدمة ابن خلدون» في المحادثة المشفّرة — اضغط للتحميل المباشر إلى مكتبتك.",
                            style = Glass.type.footnote,
                            color = c.textSecondary,
                        )
                    }
                }
            }

            val formCard: @Composable (Modifier) -> Unit = { mod ->
                Column(
                    mod
                        .shadow(8.dp, RoundedCornerShape(24.dp))
                        .clip(RoundedCornerShape(24.dp))
                        .background(cardBg)
                        .border(0.8.dp, c.separator, RoundedCornerShape(24.dp))
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        if (isSignUp) "إنشاء حساب جديد" else "أهلاً بك من جديد",
                        style = Glass.type.title2,
                        color = c.text,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(14.dp))

                    // Segmented Tabs (تسجيل الدخول / حساب جديد)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(softSurface)
                            .padding(4.dp),
                    ) {
                        listOf(false to "تسجيل الدخول", true to "حساب جديد").forEach { (signup, label) ->
                            val sel = isSignUp == signup
                            Box(
                                Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(11.dp))
                                    .background(if (sel) accentWarm.copy(alpha = if (c.dark) 0.28f else 0.18f) else Color.Transparent)
                                    .clickable { isSignUp = signup; errorMsg = null }
                                    .padding(vertical = 10.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(label, style = Glass.type.subhead, color = if (sel) c.text else c.textSecondary, fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal)
                            }
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    // Official-style Google Sign-In Button
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (c.dark) Color.White.copy(alpha = 0.08f) else Color.White)
                            .border(1.dp, c.separator, RoundedCornerShape(14.dp))
                            .clickable(enabled = !busy) {
                                if (!charterAccepted) {
                                    charterDialog = true
                                    return@clickable
                                }
                                onLaunchGooglePicker()
                            }
                            .padding(vertical = 12.dp, horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        GoogleGLogo(Modifier.size(20.dp))
                        Spacer(Modifier.width(10.dp))
                        Text("المتابعة بحساب جوجل", style = Glass.type.headline, color = c.text, fontWeight = FontWeight.SemiBold)
                    }

                    Spacer(Modifier.height(6.dp))
                    Text(
                        "اختيار مباشر من حسابات Google على جهازك · أو أدخل بريد Google يدوياً",
                        style = Glass.type.caption,
                        color = c.textTertiary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.clickable {
                            if (!charterAccepted) charterDialog = true else googleManualDialog = true
                        },
                    )

                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        HorizontalDivider(Modifier.weight(1f), color = c.separator)
                        Text("  أو بالبريد الإلكتروني  ", style = Glass.type.caption, color = c.textSecondary)
                        HorizontalDivider(Modifier.weight(1f), color = c.separator)
                    }
                    Spacer(Modifier.height(12.dp))

                    if (isSignUp) {
                        OutlinedTextField(
                            value = displayName,
                            onValueChange = { displayName = it.take(40) },
                            label = { Text("الاسم الظاهر في المجتمع") },
                            leadingIcon = { Icon(Icons.Outlined.Person, null) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                        )
                        Spacer(Modifier.height(8.dp))
                    }

                    OutlinedTextField(
                        value = email,
                        onValueChange = { email = it.trim() },
                        label = { Text("البريد الإلكتروني") },
                        placeholder = { Text("name@gmail.com") },
                        leadingIcon = { Icon(Icons.Outlined.Email, null) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                    )
                    Spacer(Modifier.height(8.dp))

                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("كلمة المرور") },
                        leadingIcon = { Icon(Icons.Outlined.Lock, null) },
                        trailingIcon = {
                            IconButton(onClick = { showPassword = !showPassword }) {
                                Icon(if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility, null)
                            }
                        },
                        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                    )

                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { rememberMe = !rememberMe }) {
                            Checkbox(rememberMe, { rememberMe = it }, colors = CheckboxDefaults.colors(checkedColor = accentWarm))
                            Text("تذكرني", style = Glass.type.footnote, color = c.textSecondary)
                        }
                        Text(
                            "قراءة ميثاق الأمان",
                            style = Glass.type.footnote,
                            color = accentWarm,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clickable { charterDialog = true },
                        )
                    }

                    // Mandatory Community Safety Charter Consent Checkbox
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(softSurface)
                            .clickable { charterAccepted = !charterAccepted }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(charterAccepted, { charterAccepted = it }, colors = CheckboxDefaults.colors(checkedColor = accentWarm))
                        Text(
                            "أوافق إجبارياً على الشروط وميثاق مجتمع سطور الآمن (حظر فوري وتلقائي لأي صور أو فيديوهات أو نصوص مسيئة أو غير لائقة).",
                            style = Glass.type.caption,
                            color = c.text,
                        )
                    }

                    errorMsg?.let { err ->
                        Spacer(Modifier.height(8.dp))
                        Text(err, style = Glass.type.footnote, color = Color(0xFFE5484D), modifier = Modifier.fillMaxWidth())
                    }

                    Spacer(Modifier.height(14.dp))
                    Button(
                        onClick = {
                            if (!charterAccepted) {
                                errorMsg = "يرجى الموافقة على ميثاق مجتمع سطور الآمن للمتابعة."
                                return@Button
                            }
                            busy = true
                            errorMsg = null
                            scope.launch {
                                val res = CommunityStore.signInWithEmail(ctx, email, password, displayName, isSignUp, charterAccepted)
                                busy = false
                                if (res.isSuccess) onAuthenticated()
                                else errorMsg = res.exceptionOrNull()?.message ?: "تعذّر تسجيل الدخول"
                            }
                        },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = accentWarm, contentColor = Color.White),
                    ) {
                        Text(
                            if (busy) "جارٍ التحقق..." else if (isSignUp) "إنشاء الحساب والدخول" else "دخول",
                            style = Glass.type.headline,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }

            if (wide) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.Top) {
                    valueCard(Modifier.weight(1f))
                    formCard(Modifier.weight(1f))
                }
            } else {
                formCard(Modifier.fillMaxWidth())
                Spacer(Modifier.height(14.dp))
                valueCard(Modifier.fillMaxWidth())
            }
        }
    }

    if (charterDialog) {
        GlassDialog(
            onDismiss = { charterDialog = false },
            title = "ميثاق مجتمع سطور الآمن (إجباري)",
            confirm = {
                GlassTextAction("أوافق وألتزم بالكامل", {
                    charterAccepted = true
                    charterDialog = false
                })
            },
            dismiss = { GlassTextAction("إغلاق", { charterDialog = false }, c.textSecondary) },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("حرصاً على بيئة قراءة نظيفة وآمنة لجميع الأعمار، يلتزم كل عضو بما يلي:", style = Glass.type.subhead, color = c.text, fontWeight = FontWeight.Bold)
                Text("1. يُمنع منعاً باتاً رفع أو إرسال أي صور أو فيديوهات أو نصوص إباحية أو خادشة للحياء.", style = Glass.type.footnote, color = c.textSecondary)
                Text("2. يُمنع السبّ أو التحرش أو خطاب الكراهية أو الروابط الاحتيالية.", style = Glass.type.footnote, color = c.textSecondary)
                Text("3. يتم فحص كل نص وصورة وإطارات الفيديو محلياً على الجهاز قبل الرفع بواسطة نظام الحماية التلقائي.", style = Glass.type.footnote, color = c.textSecondary)
                Text("4. نظام العقوبات الفوري: المخالفة الأولى حظر وتحذير، الثانية كتم تلقائي 24 ساعة، الثالثة تعليق تلقائي للحساب وإرسال بلاغ للوحة سطور.", style = Glass.type.footnote, color = c.textSecondary)
            }
        }
    }

    if (googleManualDialog) {
        var gMail by remember { mutableStateOf(email) }
        var gName by remember { mutableStateOf(displayName) }
        GlassDialog(
            onDismiss = { googleManualDialog = false },
            title = "المتابعة بحساب Google",
            confirm = {
                GlassTextAction("متابعة", {
                    busy = true
                    googleManualDialog = false
                    scope.launch {
                        val res = CommunityStore.signInWithGoogle(ctx, gMail, gName, true)
                        busy = false
                        if (res.isSuccess) onAuthenticated()
                        else errorMsg = res.exceptionOrNull()?.message
                    }
                })
            },
            dismiss = { GlassTextAction("إلغاء", { googleManualDialog = false }, c.textSecondary) },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(gMail, { gMail = it.trim() }, label = { Text("بريد Google (@gmail.com)") }, singleLine = true, shape = RoundedCornerShape(12.dp))
                OutlinedTextField(gName, { gName = it.take(40) }, label = { Text("الاسم المعروض") }, singleLine = true, shape = RoundedCornerShape(12.dp))
            }
        }
    }
}

@Composable
private fun GoogleGLogo(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val stroke = size.minDimension * 0.19f
        val inset = stroke / 2f
        val arcSize = Size(size.width - stroke, size.height - stroke)
        val topLeft = Offset(inset, inset)
        drawArc(Color(0xFFEA4335), -145f, 100f, false, topLeft, arcSize, style = Stroke(stroke, cap = StrokeCap.Butt))
        drawArc(Color(0xFFFBBC05), 145f, 70f, false, topLeft, arcSize, style = Stroke(stroke, cap = StrokeCap.Butt))
        drawArc(Color(0xFF34A853), 45f, 100f, false, topLeft, arcSize, style = Stroke(stroke, cap = StrokeCap.Butt))
        drawArc(Color(0xFF4285F4), -10f, 58f, false, topLeft, arcSize, style = Stroke(stroke, cap = StrokeCap.Butt))
        drawLine(Color(0xFF4285F4), Offset(size.width * 0.52f, size.height * 0.5f), Offset(size.width - inset, size.height * 0.5f), strokeWidth = stroke)
    }
}
