package br.com.rideassist.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

@Composable
fun AuthScreen(repository: AuthRepository, onAuthenticated: suspend () -> Unit) {
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var createAccount by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("JAN CAR", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
            Text(if (createAccount) "Crie sua conta" else "Entre na sua conta", style = MaterialTheme.typography.titleLarge)
            Text("Use seu e-mail e uma senha com pelo menos 8 caracteres.")
            OutlinedTextField(email, { email = it }, label = { Text("E-mail") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), modifier = Modifier.fillMaxWidth())
            OutlinedTextField(password, { password = it }, label = { Text("Senha") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth())
            message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(onClick = {
                if (!busy) scope.launch {
                    busy = true; message = null
                    try {
                        if (createAccount) {
                            repository.signUp(email, password)
                            message = "Conta criada. Se solicitado, confirme o e-mail e depois entre."
                            createAccount = false
                        } else {
                            repository.signIn(email, password)
                            onAuthenticated()
                        }
                    } catch (e: Exception) {
                        message = e.message ?: "Não foi possível concluir. Verifique os dados e tente novamente."
                    } finally { busy = false }
                }
            }, enabled = !busy && email.isNotBlank() && password.length >= 8, modifier = Modifier.fillMaxWidth()) {
                if (busy) CircularProgressIndicator() else Text(if (createAccount) "Criar conta" else "Entrar")
            }
            TextButton(onClick = { createAccount = !createAccount; message = null }) {
                Text(if (createAccount) "Já tenho conta — entrar" else "Ainda não tenho conta — cadastrar")
            }
        }
    }
}
