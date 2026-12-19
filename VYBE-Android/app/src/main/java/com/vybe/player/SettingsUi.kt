@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.vybe.player

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
fun SettingsScreen(vm: MainViewModel) {
    val context = LocalContext.current
    val dim = MaterialTheme.colorScheme.onSurfaceVariant
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importCookies(uri)
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
        Text(
            "Configurações", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )

        SectionCard("Biblioteca") {
            Text("Pasta das músicas:", style = MaterialTheme.typography.bodySmall, color = dim)
            Text(Library.root(context).absolutePath, style = MaterialTheme.typography.bodySmall)
            Text("${vm.tracks.size} músicas em ${vm.playlists.size} playlists", style = MaterialTheme.typography.bodySmall, color = dim)
            Text("Formatos que aparecem no player", fontWeight = FontWeight.SemiBold)
            Text("Os desmarcados não aparecem nem tocam.", style = MaterialTheme.typography.bodySmall, color = dim)
            Library.ALL_FORMATS.chunked(4).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    row.forEach { format ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = format !in vm.ignoredFormats, onCheckedChange = { vm.setFormatEnabled(format, it) })
                            Text(format.uppercase())
                        }
                    }
                }
            }
        }

        SectionCard("Aparência") {
            SwitchRow("Capa da música tocando como papel de parede", vm.wallpaper) { vm.setWallpaperEnabled(it) }
            Text(
                "A capa fica desfocada ao fundo e muda a cada música. " +
                    "Clipes em vídeo de fundo ainda não existem na versão Android.",
                style = MaterialTheme.typography.bodySmall, color = dim,
            )
        }

        SectionCard("Downloads") {
            Text(
                "O formato (MP3 de 48 a 320 kbps ou MP4 de 144p ao máximo) é escolhido na aba Baixar, " +
                    "depois da busca. As músicas vão para a pasta acima e os vídeos para Filmes/VYBE.",
                style = MaterialTheme.typography.bodySmall, color = dim,
            )
        }

        SectionCard("YouTube") {
            Text(
                "Se o YouTube pedir \"confirme que você não é um robô\", importe um cookies.txt do YouTube " +
                    "(exportado no navegador do computador com uma extensão como \"Get cookies.txt LOCALLY\").",
                style = MaterialTheme.typography.bodySmall, color = dim,
            )
            Text(if (vm.cookiesInstalled) "cookies.txt: instalado" else "cookies.txt: não instalado")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { picker.launch(arrayOf("*/*")) }) { Text("Importar cookies.txt") }
                if (vm.cookiesInstalled) OutlinedButton(onClick = { vm.removeCookies() }) { Text("Remover") }
            }
        }

        SectionCard("yt-dlp") {
            Text(
                "O YouTube muda com frequência. Se os downloads pararem de funcionar, atualize o yt-dlp.",
                style = MaterialTheme.typography.bodySmall, color = dim,
            )
            OutlinedButton(onClick = { vm.updateYtDlp() }) { Text("Atualizar yt-dlp") }
            if (vm.updateStatus.isNotBlank()) Text(vm.updateStatus, style = MaterialTheme.typography.bodySmall)
        }
    }
}
