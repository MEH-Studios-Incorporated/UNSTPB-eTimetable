// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.android.ui.signin

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import net.mehstudios.etimetable.AppInfo
import net.mehstudios.etimetable.android.R
import net.mehstudios.etimetable.android.data.ActionResult
import net.mehstudios.etimetable.android.ui.components.EtIcons
import net.mehstudios.etimetable.android.ui.components.LanguageToggle
import net.mehstudios.etimetable.android.ui.components.MehCredit
import net.mehstudios.etimetable.android.ui.components.message
import net.mehstudios.etimetable.android.ui.theme.ButtonShape
import net.mehstudios.etimetable.android.ui.theme.LocalDarkTheme
import net.mehstudios.etimetable.api.ErrorCodes
import net.mehstudios.etimetable.api.MIN_PASSWORD_LENGTH
import net.mehstudios.etimetable.api.SignupRequest
import net.mehstudios.etimetable.api.isValidPhone

/** Inverts black logos to white in the dark theme. */
val invertInDark = ColorFilter.colorMatrix(
    ColorMatrix(floatArrayOf(-1f, 0f, 0f, 0f, 255f, 0f, -1f, 0f, 0f, 255f, 0f, 0f, -1f, 0f, 255f, 0f, 0f, 0f, 1f, 0f)),
)

private const val PASSWORDS_DIFFER = "passwords_differ"
private const val FIELDS_MISSING = "fields_missing"

@Composable
fun SignInScreen(
    signIn: suspend (email: String, password: String, remember: Boolean) -> ActionResult,
    signUp: suspend (form: SignupRequest, remember: Boolean) -> ActionResult,
) {
    var creating by rememberSaveable { mutableStateOf(false) }
    var firstName by rememberSaveable { mutableStateOf("") }
    var lastName by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var phone by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var repeat by rememberSaveable { mutableStateOf("") }
    var rememberMe by rememberSaveable { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var lastResult by remember { mutableStateOf<ActionResult?>(null) }
    // set by a tap on the button with empty fields, so the form does not start out red
    var showMissing by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val dark = LocalDarkTheme.current

    // the fields still empty, by their label, in the form's order
    val missing = listOfNotNull(
        R.string.first_name.takeIf { creating && firstName.isBlank() },
        R.string.last_name.takeIf { creating && lastName.isBlank() },
        R.string.email.takeIf { email.isBlank() },
        R.string.phone.takeIf { creating && phone.isBlank() },
        R.string.password.takeIf { password.isBlank() },
        R.string.password_repeat.takeIf { creating && repeat.isBlank() },
    )
    val missingNames = missing.map { stringResource(it) }
    val error = when ((lastResult as? ActionResult.Refused)?.code) {
        FIELDS_MISSING -> missingNames.takeIf { it.isNotEmpty() }
            ?.let { stringResource(R.string.error_fields_missing, it.joinToString(", ")) }
        PASSWORDS_DIFFER -> stringResource(R.string.error_passwords_differ)
        ErrorCodes.MISSING_NAME -> stringResource(R.string.error_missing_name)
        ErrorCodes.INVALID_PHONE -> stringResource(R.string.error_invalid_phone)
        else -> lastResult?.message()
    }
    fun submit() {
        if (busy) return
        if (missing.isNotEmpty()) {
            showMissing = true
            lastResult = ActionResult.Refused(FIELDS_MISSING)
            return
        }
        // the server checks these too; checking here saves a round trip
        if (creating) {
            lastResult = when {
                password.length < MIN_PASSWORD_LENGTH -> ActionResult.Refused(ErrorCodes.WEAK_PASSWORD)
                password != repeat -> ActionResult.Refused(PASSWORDS_DIFFER)
                !isValidPhone(phone) -> ActionResult.Refused(ErrorCodes.INVALID_PHONE)
                else -> null
            }
            if (lastResult != null) return
        }
        busy = true
        scope.launch {
            lastResult = if (creating) {
                signUp(
                    SignupRequest(email.trim(), password, firstName.trim(), lastName.trim(), phone.trim()),
                    rememberMe,
                )
            } else {
                signIn(email, password, rememberMe)
            }
            busy = false
        }
    }

    Scaffold { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            LanguageToggle(Modifier.align(Alignment.End).padding(top = 8.dp))
            Spacer(Modifier.height(if (creating) 4.dp else 16.dp))
            Image(
                painter = painterResource(R.drawable.faima_seal),
                contentDescription = stringResource(R.string.faima_seal),
                colorFilter = if (dark) invertInDark else null,
                modifier = Modifier.width(if (creating) 112.dp else 168.dp),
            )
            Spacer(Modifier.height(14.dp))
            Text(AppInfo.NAME, style = MaterialTheme.typography.headlineMedium)
            Text(
                stringResource(R.string.tagline),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(28.dp))
            Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                AnimatedVisibility(
                    visible = creating,
                    enter = expandVertically() + fadeIn(),
                    exit =
                    shrinkVertically() + fadeOut(),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Field(
                            firstName,
                            {
                                firstName = it
                            },
                            R.string.first_name,
                            Modifier.weight(1f),
                            KeyboardType.Text,
                            KeyboardCapitalization.Words,
                            isError =
                            showMissing && R.string.first_name in missing,
                        )
                        Field(
                            lastName,
                            {
                                lastName = it
                            },
                            R.string.last_name,
                            Modifier.weight(1f),
                            KeyboardType.Text,
                            KeyboardCapitalization.Words,
                            isError =
                            showMissing && R.string.last_name in missing,
                        )
                    }
                }
                Field(
                    email,
                    { email = it },
                    R.string.email,
                    Modifier.fillMaxWidth(),
                    KeyboardType.Email,
                    isError =
                    showMissing && R.string.email in missing,
                )
                AnimatedVisibility(
                    visible = creating,
                    enter = expandVertically() + fadeIn(),
                    exit =
                    shrinkVertically() + fadeOut(),
                ) {
                    Field(
                        phone,
                        { phone = it },
                        R.string.phone,
                        Modifier.fillMaxWidth(),
                        KeyboardType.Phone,
                        isError =
                        showMissing && R.string.phone in missing,
                    )
                }
                Field(
                    password,
                    {
                        password = it
                    },
                    R.string.password,
                    Modifier.fillMaxWidth(),
                    KeyboardType.Password,
                    secret = true,
                    isError =
                    showMissing && R.string.password in missing,
                )
                AnimatedVisibility(
                    visible = creating,
                    enter = expandVertically() + fadeIn(),
                    exit =
                    shrinkVertically() + fadeOut(),
                ) {
                    Field(
                        repeat,
                        {
                            repeat = it
                        },
                        R.string.password_repeat,
                        Modifier.fillMaxWidth(),
                        KeyboardType.Password,
                        secret = true,
                        isError =
                        showMissing && R.string.password_repeat in missing,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Checkbox(checked = rememberMe, onCheckedChange = { rememberMe = it })
                    Text(stringResource(R.string.remember_me), style = MaterialTheme.typography.bodyMedium)
                }
                if (error != null) {
                    Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelLarge)
                }
                Button(
                    shape = ButtonShape,
                    onClick = ::submit,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                ) {
                    Text(stringResource(if (creating) R.string.create_account else R.string.sign_in))
                }
                OutlinedButton(
                    shape = ButtonShape,
                    onClick = {
                        creating = !creating
                        lastResult = null
                        showMissing = false
                    },
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                ) {
                    Text(stringResource(if (creating) R.string.have_account else R.string.create_account))
                }
            }
            Spacer(Modifier.weight(1f).height(32.dp))
            MehCredit(Modifier.padding(vertical = 20.dp), small = true)
        }
    }
}

@Composable
private fun Field(
    value: String,
    onChange: (String) -> Unit,
    label: Int,
    modifier: Modifier,
    type: KeyboardType,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.None,
    secret: Boolean = false,
    isError: Boolean = false,
) {
    var revealed by rememberSaveable { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(stringResource(label)) },
        isError = isError,
        singleLine = true,
        visualTransformation = if (secret && !revealed) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(
            keyboardType = type,
            capitalization = capitalization,
            imeAction = ImeAction.Next,
        ),
        trailingIcon = if (secret) {
            {
                IconButton(onClick = { revealed = !revealed }) {
                    Icon(
                        imageVector = if (revealed) EtIcons.EyeOff else EtIcons.Eye,
                        contentDescription = stringResource(
                            if (revealed) R.string.hide_password else R.string.show_password,
                        ),
                    )
                }
            }
        } else {
            null
        },
        modifier = modifier,
    )
}
