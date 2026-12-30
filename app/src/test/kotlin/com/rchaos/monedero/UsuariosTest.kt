package com.rchaos.monedero

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.rchaos.monedero.data.UserDto
import com.rchaos.monedero.ui.MonederoTheme
import com.rchaos.monedero.ui.screens.UserFormScreen
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class UsuariosTest {
    @get:Rule val rule = createComposeRule()

    @Test fun soloElUsuarioMasterNoSePuedeDesactivar() {
        val rodys = UserDto("b", "Rodys Chao", "rodys", "master"); var user by mutableStateOf(rodys)
        rule.setContent { MonederoTheme { UserFormScreen(user, false, false, null, {}) { _, _, _, _, _ -> } } }
        val button = { rule.onNodeWithText("Desactivar usuario") }; val note = { rule.onNodeWithText("El usuario master no se puede desactivar.") }
        button().assertExists(); note().assertDoesNotExist()
        rule.runOnIdle { user = rodys.copy(id = "a", username = "master") }
        button().assertDoesNotExist(); note().assertExists()
        // Si ya estuviera desactivado, se puede reactivar.
        rule.runOnIdle { user = user.copy(active = false) }
        rule.onNodeWithText("Reactivar usuario").assertExists(); note().assertDoesNotExist()
    }
}
