package com.xentoryxlabs.mayacompanion

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/** Sign-up and forgotten-password steps shown inside the sign-in panel. [setMode] moves to another step ("login", "register", "forgot", "reset"). */
@Composable
fun AuthExtra(model: Model, mode: String, email0: String, setMode: (String, String?, String) -> Unit, onDone: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var email by remember(email0) { mutableStateOf(email0) }
    var pass by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun run(block: suspend () -> Outcome<Unit>, ok: () -> Unit) {
        if (busy) return
        busy = true; err = null
        scope.launch { when (val r = block()) { is Outcome.Ok -> ok(); is Outcome.Fail -> err = r.message }; busy = false }
    }

    when (mode) {
        "register" -> {
            T("Create account", 32.sp, FontWeight.Bold, spacing = (-.8).sp)
            Field("Your name", name, { name = it.take(60) })
            Field("Email", email, { email = it })
            Field("Password (8+ characters)", pass, { pass = it }, password = true, onEnter = { })
            err?.let { T(it, 13.sp, color = Pal.Bad) }
            val can = !busy && name.isNotBlank() && email.contains("@") && pass.length >= 8
            Btn(if (busy) "Creating…" else "Create account", { run({ model.api.register(name, email, pass) }, onDone) }, Modifier.fillMaxWidth(), enabled = can)
            T("You will get an email with a code to verify it. Adding a Maya is done from the phone app (or Chrome on the web version).", 12.sp, color = Pal.Dim, lineHeight = 17.sp)
        }
        "forgot" -> {
            T("Forgot password", 32.sp, FontWeight.Bold, spacing = (-.8).sp)
            T("We email you a code to choose a new password.", 13.sp, color = Pal.Dim)
            Field("Email", email, { email = it }, onEnter = { })
            err?.let { T(it, 13.sp, color = Pal.Bad) }
            Btn(if (busy) "Sending…" else "Send code", { run({ model.api.forgotPassword(email) }, { setMode("reset", "We sent a code to ${email.trim()}. It may take a minute.", email) }) }, Modifier.fillMaxWidth(), enabled = !busy && email.contains("@"))
            Btn("I already have a code", { setMode("reset", null, email) }, Modifier.fillMaxWidth(), dark = false)
        }
        "reset" -> {
            T("New password", 32.sp, FontWeight.Bold, spacing = (-.8).sp)
            Field("Email", email, { email = it })
            Field("Code from the email", code, { code = it.filter { c -> c.isLetterOrDigit() }.take(12) })
            Field("New password (8+ characters)", pass, { pass = it }, password = true)
            err?.let { T(it, 13.sp, color = Pal.Bad) }
            Btn(if (busy) "Saving…" else "Change password", { run({ model.api.resetPassword(email, code, pass) }, { setMode("login", "Password changed. Sign in with the new one.", email) }) }, Modifier.fillMaxWidth(), enabled = !busy && email.contains("@") && code.isNotBlank() && pass.length >= 8)
        }
    }
    T("Back to sign in", 13.sp, FontWeight.SemiBold, Pal.Dim, Modifier.clickable { setMode("login", null, email) }.padding(vertical = 4.dp))
}

/** Shown in Settings while the account's email is not verified yet. */
@Composable
fun VerifyEmailCard(model: Model) {
    val scope = rememberCoroutineScope()
    var sent by remember { mutableStateOf(false) }
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    Card(Modifier.fillMaxWidth(), Pal.Butter) {
        T("Verify your email", 16.sp, FontWeight.Bold)
        T("Some things (like a forgotten password) need a verified email.", 12.5.sp, color = Pal.Dim)
        Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (sent) {
                Field("Code from the email", code, { code = it.filter { c -> c.isLetterOrDigit() }.take(12) })
                Btn(if (busy) "Checking…" else "Verify", {
                    busy = true; note = null
                    scope.launch {
                        when (val r = model.api.confirmVerification(code)) { is Outcome.Ok -> { model.load() }; is Outcome.Fail -> note = r.message }
                        busy = false
                    }
                }, enabled = !busy && code.isNotBlank())
            }
            Btn(if (sent) "Send the code again" else "Send me a code", {
                busy = true; note = null
                scope.launch {
                    when (val r = model.api.sendVerification()) {
                        is Outcome.Ok -> if (r.value.alreadyVerified) model.load() else { sent = true; note = "Code sent. Check your email." }
                        is Outcome.Fail -> note = r.message
                    }
                    busy = false
                }
            }, dark = !sent, enabled = !busy)
            note?.let { T(it, 13.sp, color = Pal.Dim) }
        }
    }
}

/** Deleting the account for good, behind a password check. */
@Composable
fun DeleteAccountCard(model: Model) {
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf(false) }
    var pass by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    Card(Modifier.fillMaxWidth()) {
        T("Delete account", 16.sp, FontWeight.Bold, Pal.Bad)
        T("This removes your account, your Mayas' link to you and your data from the server. It cannot be undone.", 12.5.sp, color = Pal.Dim, lineHeight = 17.sp)
        Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!open) Btn("Delete my account…", { open = true }, dark = false)
            else {
                Field("Your password", pass, { pass = it }, password = true)
                note?.let { T(it, 13.sp, color = Pal.Bad) }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Btn(if (busy) "Deleting…" else "Yes, delete everything", {
                        busy = true; note = null
                        scope.launch {
                            when (val r = model.api.deleteAccount(pass)) { is Outcome.Ok -> model.signOut(); is Outcome.Fail -> note = r.message }
                            busy = false
                        }
                    }, enabled = !busy && pass.isNotBlank())
                    Btn("Keep it", { open = false; pass = ""; note = null }, dark = false)
                }
            }
        }
    }
}
