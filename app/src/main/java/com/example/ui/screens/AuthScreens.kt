package com.example.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.LockReset
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.core.view.WindowCompat
import com.example.BuildConfig
import com.example.R
import com.example.data.repository.GembaRepository
import com.example.ui.components.NumericPinKeypad
import com.example.ui.components.PinDots
import com.example.ui.theme.KenGenBrandOrangeAccent
import com.example.ui.theme.KenGenBrandPurpleAccent
import com.example.ui.theme.KenGenSteel
import com.example.ui.theme.KenGenSteelDeep
import com.example.ui.theme.KenGenTopBarSubtitle
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.SafetyAmber
import com.example.ui.theme.SafetyAmberOnSoft
import com.example.ui.theme.SafetyAmberSoft
import com.example.ui.theme.SafetyCrimson
import com.example.ui.theme.SafetyCrimsonOnSoft
import com.example.ui.theme.SafetyCrimsonSoft
import com.example.ui.theme.SignInBannerBottomDark
import com.example.ui.theme.SignInBannerBottomLight
import com.example.ui.theme.SignInBannerTopDark
import com.example.ui.theme.SignInBannerTopLight

@Composable
fun SignInScreen(
    isLoading: Boolean,
    errorMessage: String?,
    isOnline: Boolean,
    ownerIsActivated: Boolean,
    onSignIn: (staffNumber: String, pin: String) -> Unit,
    onOpenActivate: (staffNumber: String) -> Unit,
    onOpenForgotPin: (staffNumber: String) -> Unit,
    onClearError: () -> Unit,
) {
    var staffNumber by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }
    var isPinActive by remember { mutableStateOf(false) }

    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val view = LocalView.current
    val isDark = isSystemInDarkTheme()

    val bannerTop = if (isDark) SignInBannerTopDark else SignInBannerTopLight
    val bannerBottom = if (isDark) SignInBannerBottomDark else SignInBannerBottomLight
    val pageBackground = MaterialTheme.colorScheme.background

    // Keep status bar icons dark and legible over the soft steel-mist KenGen banner.
    DisposableEffect(view) {
        val window = view.context.findActivity()?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        val previousLightStatusBars = controller?.isAppearanceLightStatusBars
        if (controller != null) {
            controller.isAppearanceLightStatusBars = true
        }
        onDispose {
            if (controller != null && previousLightStatusBars != null) {
                controller.isAppearanceLightStatusBars = previousLightStatusBars
            }
        }
    }

    val pinScale by animateFloatAsState(
        targetValue = if (isPinActive) 1.04f else 1f,
        animationSpec = spring(
            dampingRatio = 0.6f,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "pin_box_scale",
    )
    val pinElevation by animateDpAsState(
        targetValue = if (isPinActive) 10.dp else 0.dp,
        animationSpec = tween(durationMillis = 180),
        label = "pin_box_elevation",
    )
    val pinBorderWidth by animateDpAsState(
        targetValue = if (isPinActive) 2.5.dp else 1.dp,
        animationSpec = tween(durationMillis = 150),
        label = "pin_box_border_width",
    )
    val pinBorderColor by animateColorAsState(
        targetValue = if (isPinActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
        animationSpec = tween(durationMillis = 150),
        label = "pin_box_border_color",
    )
    val pinLabelColor by animateColorAsState(
        targetValue = if (isPinActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = tween(durationMillis = 150),
        label = "pin_label_color",
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        bannerBottom.copy(alpha = if (isDark) 0.14f else 0.24f),
                        pageBackground,
                        pageBackground,
                    )
                )
            )
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = {
                        focusManager.clearFocus()
                        keyboardController?.hide()
                        isPinActive = false
                    }
                )
            },
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Eye-friendly muted steel-mist hero banner keeping the full KenGen logo crisp
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("signin_kengen_hero"),
                color = bannerBottom,
                shape = RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp),
                shadowElevation = 4.dp,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(bannerTop, bannerBottom)
                            )
                        )
                        .drawBehind {
                            // Subtle corner washes echoing KenGen's purple and orange crescents
                            drawCircle(
                                brush = Brush.radialGradient(
                                    colors = listOf(
                                        KenGenBrandPurpleAccent.copy(alpha = 0.12f),
                                        Color.Transparent,
                                    ),
                                    center = Offset(size.width * 0.12f, size.height * 0.18f),
                                    radius = size.width * 0.65f,
                                ),
                                radius = size.width * 0.65f,
                                center = Offset(size.width * 0.12f, size.height * 0.18f),
                            )
                            drawCircle(
                                brush = Brush.radialGradient(
                                    colors = listOf(
                                        KenGenBrandOrangeAccent.copy(alpha = 0.13f),
                                        Color.Transparent,
                                    ),
                                    center = Offset(size.width * 0.90f, size.height * 0.85f),
                                    radius = size.width * 0.60f,
                                ),
                                radius = size.width * 0.60f,
                                center = Offset(size.width * 0.90f, size.height * 0.85f),
                            )
                        }
                        .statusBarsPadding(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Image(
                            painter = painterResource(R.drawable.ic_kengen_logo_watermark),
                            contentDescription = "KenGen — Energy for the nation",
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 112.dp, max = 148.dp)
                                .height(132.dp)
                                .testTag("signin_kengen_logo"),
                            contentScale = ContentScale.Fit,
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Image(
                                painter = painterResource(R.drawable.ic_gemba_icon),
                                contentDescription = "Gemba app icon",
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .testTag("signin_gemba_icon"),
                                contentScale = ContentScale.Crop,
                            )
                            Column(horizontalAlignment = Alignment.Start) {
                                Text(
                                    text = "Gemba",
                                    style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.ExtraBold),
                                    color = KenGenSteelDeep,
                                )
                                Text(
                                    text = "Staff Task Board • Field Operations",
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                    color = if (isDark) KenGenSteelDeep.copy(alpha = 0.86f) else KenGenSteel,
                                )
                            }
                        }
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .background(
                                Brush.horizontalGradient(
                                    colors = listOf(
                                        KenGenSteel,
                                        KenGenBrandPurpleAccent,
                                        KenGenBrandOrangeAccent,
                                    )
                                )
                            )
                    )
                }
            }

            // Form Card
            Column(
                modifier = Modifier
                    .widthIn(max = 480.dp)
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (!isOnline) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        color = SafetyCrimsonSoft,
                        contentColor = SafetyCrimsonOnSoft,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, SafetyCrimson.copy(alpha = 0.3f)),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Default.CloudOff, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text(
                                "Sign in requires an internet connection.",
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                            )
                        }
                    }
                }

                // Prototype owner hint for quick first-launch verification (debug builds only)
                if (BuildConfig.DEBUG) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        color = SafetyAmberSoft,
                        contentColor = SafetyAmberOnSoft,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, SafetyAmber.copy(alpha = 0.45f)),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    if (ownerIsActivated) "Prototype Owner account" else "First-run Owner setup (prototype)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SafetyAmberOnSoft,
                                )
                                Text(
                                    if (ownerIsActivated) {
                                        "Staff # ${GembaRepository.OWNER_STAFF_NUMBER}  •  Use your PIN"
                                    } else {
                                        "Staff # ${GembaRepository.OWNER_STAFF_NUMBER}  •  Code ${GembaRepository.OWNER_PROTOTYPE_ACTIVATION_CODE} (24h)"
                                    },
                                    fontFamily = MonoFontFamily,
                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                                    color = SafetyAmberOnSoft,
                                )
                            }
                            TextButton(
                                onClick = {
                                    if (ownerIsActivated) {
                                        staffNumber = GembaRepository.OWNER_STAFF_NUMBER
                                        pin = ""
                                        focusManager.clearFocus()
                                        keyboardController?.hide()
                                        isPinActive = true
                                        onClearError()
                                    } else {
                                        onOpenActivate(GembaRepository.OWNER_STAFF_NUMBER)
                                    }
                                },
                                modifier = Modifier.testTag("fill_owner_button"),
                            ) {
                                Text(
                                    if (ownerIsActivated) "Fill" else "Activate",
                                    fontWeight = FontWeight.ExtraBold,
                                    color = KenGenSteelDeep,
                                )
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = staffNumber,
                    onValueChange = {
                        staffNumber = it.uppercase().filter { ch -> ch.isLetterOrDigit() }.take(16)
                        onClearError()
                    },
                    label = { Text("Staff number") },
                    placeholder = { Text("e.g. Kgn71590") },
                    leadingIcon = { Icon(Icons.Default.Badge, contentDescription = null) },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.titleMedium.copy(fontFamily = MonoFontFamily),
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Characters,
                        keyboardType = KeyboardType.Ascii,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { state ->
                            if (state.isFocused) {
                                isPinActive = false
                            }
                        }
                        .testTag("staff_number_input"),
                )

                Surface(
                    onClick = {
                        focusManager.clearFocus()
                        keyboardController?.hide()
                        isPinActive = true
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .zIndex(if (isPinActive) 1f else 0f)
                        .graphicsLayer {
                            scaleX = pinScale
                            scaleY = pinScale
                        }
                        .testTag("pin_entry_box"),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = if (isPinActive) 4.dp else 0.dp,
                    shadowElevation = pinElevation,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(pinBorderWidth, pinBorderColor),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = if (isPinActive) "4-digit PIN (active)" else "4-digit PIN",
                            style = if (isPinActive) {
                                MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold)
                            } else {
                                MaterialTheme.typography.labelLarge
                            },
                            color = pinLabelColor,
                        )
                        PinDots(pinLength = pin.length)
                    }
                }

                if (!errorMessage.isNullOrBlank()) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("auth_error_banner"),
                        color = SafetyCrimsonSoft,
                        contentColor = SafetyCrimsonOnSoft,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, SafetyCrimson.copy(alpha = 0.35f)),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Default.ErrorOutline, contentDescription = null, modifier = Modifier.size(20.dp))
                            Text(
                                text = errorMessage,
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            )
                        }
                    }
                }

                NumericPinKeypad(
                    enabled = !isLoading,
                    onDigit = { d ->
                        focusManager.clearFocus()
                        keyboardController?.hide()
                        isPinActive = true
                        if (pin.length < 4) {
                            pin += d
                            onClearError()
                        }
                    },
                    onBackspace = {
                        focusManager.clearFocus()
                        keyboardController?.hide()
                        isPinActive = true
                        if (pin.isNotEmpty()) pin = pin.dropLast(1)
                    },
                )

                Button(
                    onClick = { onSignIn(staffNumber, pin) },
                    enabled = !isLoading && staffNumber.isNotBlank() && pin.length == 4,
                    colors = ButtonDefaults.buttonColors(containerColor = KenGenSteel, contentColor = Color.White),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .testTag("sign_in_button"),
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            color = Color.White,
                            strokeWidth = 2.5.dp,
                        )
                    } else {
                        Text("Sign in", style = MaterialTheme.typography.titleMedium)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = { onOpenActivate(staffNumber) },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 50.dp)
                            .testTag("activate_account_button"),
                    ) {
                        Icon(Icons.Default.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(6.dp))
                        Text("Activate", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { onOpenForgotPin(staffNumber) },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 50.dp)
                            .testTag("forgot_pin_button"),
                    ) {
                        Icon(Icons.Default.LockReset, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(6.dp))
                        Text("Forgot PIN", maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
fun RedeemCodeScreen(
    isActivation: Boolean,
    initialStaffNumber: String,
    isLoading: Boolean,
    errorMessage: String?,
    prototypeOwnerStaffNumber: String? = null,
    prototypeOwnerActivationCode: String? = null,
    onSubmit: (staffNumber: String, code: String, newPin: String) -> Unit,
    onBack: () -> Unit,
    onClearError: () -> Unit,
) {
    BackHandler(onBack = onBack)

    val showPrototypeHint = isActivation &&
        BuildConfig.DEBUG &&
        !prototypeOwnerStaffNumber.isNullOrBlank() &&
        !prototypeOwnerActivationCode.isNullOrBlank()

    var staffNumber by remember {
        mutableStateOf(
            initialStaffNumber.ifBlank {
                if (showPrototypeHint) prototypeOwnerStaffNumber.orEmpty() else ""
            }
        )
    }
    var code by remember {
        mutableStateOf(if (showPrototypeHint) prototypeOwnerActivationCode.orEmpty() else "")
    }
    var newPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var localError by remember { mutableStateOf<String?>(null) }

    val displayError = localError ?: errorMessage

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .navigationBarsPadding()
            .imePadding(),
    ) {
        Surface(color = KenGenSteel, contentColor = Color.White, modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack, modifier = Modifier.testTag("redeem_back_button")) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                }
                Column {
                    Text(
                        if (isActivation) "Activate account" else "Reset PIN",
                        style = MaterialTheme.typography.titleLarge,
                        color = Color.White,
                    )
                    Text(
                        "Enter the 6-digit code from a Supervisor or Assistant Manager",
                        style = MaterialTheme.typography.bodySmall,
                        color = KenGenTopBarSubtitle,
                    )
                }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp)
                .background(SafetyAmber),
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (showPrototypeHint) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        color = SafetyAmberSoft,
                        contentColor = SafetyAmberOnSoft,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, SafetyAmber.copy(alpha = 0.45f)),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "Seeded prototype activation code (24h, one-time)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SafetyAmberOnSoft,
                                )
                                Text(
                                    "Staff # $prototypeOwnerStaffNumber  •  Code $prototypeOwnerActivationCode",
                                    fontFamily = MonoFontFamily,
                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                                    color = SafetyAmberOnSoft,
                                )
                            }
                            TextButton(
                                onClick = {
                                    staffNumber = prototypeOwnerStaffNumber.orEmpty()
                                    code = prototypeOwnerActivationCode.orEmpty()
                                    localError = null
                                    onClearError()
                                },
                                modifier = Modifier.testTag("fill_prototype_code_button"),
                            ) {
                                Text("Fill", fontWeight = FontWeight.ExtraBold, color = KenGenSteelDeep)
                            }
                        }
                    }
                }

                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = if (isActivation) {
                            "Enter your one-time activation code below and choose a 4-digit PIN. Supervisor-issued codes last 30 minutes."
                        } else {
                            "Ask a Supervisor or Assistant Manager for a 30-minute PIN reset code. They never see your PIN."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(14.dp),
                    )
                }

                OutlinedTextField(
                    value = staffNumber,
                    onValueChange = {
                        staffNumber = it.uppercase().filter { ch -> ch.isLetterOrDigit() }.take(16)
                        localError = null
                        onClearError()
                    },
                    label = { Text("Staff number") },
                    placeholder = { Text("e.g. KG104") },
                    leadingIcon = { Icon(Icons.Default.Badge, contentDescription = null) },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = MonoFontFamily),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    modifier = Modifier.fillMaxWidth().testTag("redeem_staff_input"),
                )

                OutlinedTextField(
                    value = code,
                    onValueChange = {
                        code = it.filter(Char::isDigit).take(6)
                        localError = null
                        onClearError()
                    },
                    label = { Text("6-digit one-time code") },
                    placeholder = { Text("123456") },
                    leadingIcon = { Icon(Icons.Default.Key, contentDescription = null) },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.headlineMedium.copy(fontFamily = MonoFontFamily),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth().testTag("redeem_code_input"),
                )

                OutlinedTextField(
                    value = newPin,
                    onValueChange = {
                        newPin = it.filter(Char::isDigit).take(4)
                        localError = null
                    },
                    label = { Text("New 4-digit PIN") },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.headlineMedium.copy(fontFamily = MonoFontFamily),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth().testTag("redeem_new_pin_input"),
                )

                OutlinedTextField(
                    value = confirmPin,
                    onValueChange = {
                        confirmPin = it.filter(Char::isDigit).take(4)
                        localError = null
                    },
                    label = { Text("Confirm 4-digit PIN") },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.headlineMedium.copy(fontFamily = MonoFontFamily),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth().testTag("redeem_confirm_pin_input"),
                )

                if (!displayError.isNullOrBlank()) {
                    Surface(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)),
                        color = SafetyCrimsonSoft,
                        contentColor = SafetyCrimsonOnSoft,
                    ) {
                        Text(
                            displayError,
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }

                Button(
                    onClick = {
                        if (newPin != confirmPin) {
                            localError = "The two PINs do not match."
                            return@Button
                        }
                        onSubmit(staffNumber, code, newPin)
                    },
                    enabled = !isLoading && staffNumber.isNotBlank() && code.length == 6 && newPin.length == 4 && confirmPin.length == 4,
                    colors = ButtonDefaults.buttonColors(containerColor = KenGenSteel, contentColor = Color.White),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .testTag("redeem_submit_button"),
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), color = Color.White)
                    } else {
                        Text(
                            if (isActivation) "Activate & sign in" else "Save new PIN",
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                }
            }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

