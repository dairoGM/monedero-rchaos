package com.rchaos.monedero.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rchaos.monedero.R
import com.rchaos.monedero.data.Check
import com.rchaos.monedero.ui.*

@Composable
fun LoadingScreen() = Box(Modifier.fillMaxSize().background(C.Bg), Alignment.Center) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Image(painterResource(R.drawable.logo), "RCHAO’S", Modifier.width(130.dp)); Gap(32.dp); CircularProgressIndicator(color = C.Gold)
    }
}

@Composable
fun LoginScreen(busy: Boolean, error: String?, onLogin: (String, String) -> Unit) {
    var user by rememberSaveable { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    val go = { if (!busy && user.isNotBlank() && pass.isNotEmpty()) onLogin(user, pass) }
    Column(Modifier.fillMaxSize().background(C.Bg).imePadding().verticalScroll(rememberScrollState()).navigationBarsPadding()) {
        Box(Modifier.fillMaxWidth().height(340.dp).background(Brush.linearGradient(0f to Color(0xFF24262A), .85f to C.Bg)), Alignment.Center) {
            Circuits(Modifier.fillMaxSize(), top = true, alpha = .5f)
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Gap(20.dp)
                Image(painterResource(R.drawable.logo), null, Modifier.width(154.dp)); Gap(14.dp)
                T("RCHAO’S", 30, C.Gold, W7, spacing = 1.sp); Gap(8.dp)
                T("Monedero virtual", 16)
            }
        }
        Column(Modifier.padding(24.dp)) {
            H("Iniciar sesión", 24); Gap(20.dp)
            Field("Usuario", user, { user = it.trim() })
            Gap(16.dp)
            Field("Contraseña", pass, { pass = it }, password = true, ime = ImeAction.Go, onDone = go)
            ErrorLine(error); Gap(26.dp)
            GoldButton("Entrar", go, enabled = user.isNotBlank() && pass.isNotEmpty(), busy = busy); Gap(18.dp)
            T("Sin conexión puedes entrar si ya usaste esta cuenta en este teléfono.", 14, C.Muted, modifier = Modifier.fillMaxWidth(), align = TextAlign.Center)
        }
    }
}

@Composable
fun RegisterScreen(busy: Boolean, error: String?, onRegister: (String, String, String) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var user by rememberSaveable { mutableStateOf("gerente") }
    var pass by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    var tried by rememberSaveable { mutableStateOf(false) }
    val nameError = Check.fullName(name); val userError = Check.username(user); val passError = Check.password(pass)
    val againError = if (again != pass) "Las contraseñas no coinciden" else null
    Page(bottom = {
        GoldButton("Crear cuenta y entrar", { tried = true; if (listOf(nameError, userError, passError, againError).all { it == null }) onRegister(name, user, pass) }, busy = busy)
    }) {
        Gap(16.dp); Image(painterResource(R.drawable.logo), "RCHAO’S", Modifier.width(84.dp)); Gap(14.dp)
        H("Crea la cuenta del gerente", 27); Gap(10.dp)
        T("Solo aparece la primera vez. Esta cuenta administra a los demás usuarios.", 15, C.Muted); Gap(26.dp)
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Field("Nombre y apellidos", name, { name = it }, "Nombre del propietario", caps = KeyboardCapitalization.Words, error = nameError, showError = tried)
            Field("Usuario", user, { user = it.trim() }, error = userError, showError = tried)
            Field("Contraseña", pass, { pass = it }, hint = "Mínimo 8 caracteres", password = true, error = passError, showError = tried)
            Field("Repite la contraseña", again, { again = it }, password = true, ime = ImeAction.Done, error = againError, showError = tried)
        }
        ErrorLine(error)
    }
}

@Composable
fun ChangePasswordScreen(busy: Boolean, error: String?, onSave: (String, String) -> Unit, onLogout: () -> Unit) {
    var old by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    val differ = again.isNotEmpty() && again != pass
    Page(bottom = {
        GoldButton("Guardar y continuar", { onSave(old, pass) }, enabled = old.isNotEmpty() && pass.length >= 8 && again == pass, busy = busy)
        GhostButton("Cerrar sesión", onLogout)
    }) {
        Gap(16.dp); Image(painterResource(R.drawable.logo), "RCHAO’S", Modifier.width(84.dp)); Gap(14.dp)
        H("Crea tu contraseña", 27); Gap(10.dp)
        T("La que tienes te la dio el gerente. Cámbiala por una que solo sepas tú.", 15, C.Muted); Gap(26.dp)
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Field("Contraseña actual", old, { old = it }, password = true)
            Field("Contraseña nueva", pass, { pass = it }, hint = "Mínimo 8 caracteres", password = true)
            Field("Repite la contraseña nueva", again, { again = it }, hint = if (differ) "Las contraseñas no coinciden" else null, password = true, ime = ImeAction.Done)
        }
        ErrorLine(error)
    }
}
