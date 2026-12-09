package nfs.iptv

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import org.jetbrains.skia.Image as SkiaImage

val Fundo = Color(0xFF0B0F17)
val Superficie = Color(0xFF151B27)
val Superficie2 = Color(0xFF1F2737)
val Destaque = Color(0xFF00B4FF)
val TextoSuave = Color(0xFF9AA4B2)
val Ouro = Color(0xFFFFC107)
val Erro = Color(0xFFFF5C5C)

@Composable
fun TemaNFS(conteudo: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Destaque,
            onPrimary = Color.Black,
            secondary = Destaque,
            background = Fundo,
            onBackground = Color.White,
            surface = Superficie,
            onSurface = Color.White,
            surfaceVariant = Superficie2,
            onSurfaceVariant = TextoSuave,
            surfaceContainerHigh = Superficie2,
            error = Erro,
        ),
        content = conteudo,
    )
}

/** Marca uma borda azul quando o item está selecionado pelo teclado (Tab). */
fun Modifier.focavel(forma: Shape = RoundedCornerShape(10.dp)): Modifier = composed {
    var focado by remember { mutableStateOf(false) }
    this
        .onFocusChanged { focado = it.isFocused || it.hasFocus }
        .then(if (focado) Modifier.border(2.dp, Destaque, forma) else Modifier)
}

@Composable
fun Logo(tamanho: TextUnit = 22.sp) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.background(Destaque, RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 2.dp)
        ) {
            Text("NFS", color = Color.Black, fontWeight = FontWeight.Black, fontSize = tamanho)
        }
        Spacer(Modifier.width(6.dp))
        Text("IPTV", color = Color.White, fontWeight = FontWeight.Bold, fontSize = tamanho)
    }
}

/** Imagem da internet (logo do canal, capa do filme) com a inicial do nome enquanto carrega ou se falhar. */
@Composable
fun Imagem(url: String, nome: String, modifier: Modifier, corte: Boolean) {
    val bitmap by produceState<ImageBitmap?>(Imagens.naMemoria(url), url) { if (value == null && url.isNotBlank()) value = Imagens.carregar(url) }
    Box(modifier) {
        val b = bitmap
        if (b == null) {
            Box(Modifier.fillMaxSize().background(Superficie2), contentAlignment = Alignment.Center) {
                Text(
                    nome.trim().take(1).uppercase().ifEmpty { "?" },
                    color = TextoSuave, fontWeight = FontWeight.Bold, fontSize = 20.sp, textAlign = TextAlign.Center,
                )
            }
        } else {
            Image(b, null, contentScale = if (corte) ContentScale.Crop else ContentScale.Fit, modifier = Modifier.fillMaxSize())
        }
    }
}

/** Baixa as imagens com cache na memória e no disco. */
object Imagens {
    private val memoria = object : LinkedHashMap<String, ImageBitmap>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?) = size > 300
    }
    private val falhas = java.util.Collections.synchronizedSet(HashSet<String>())
    private val limite = Semaphore(8)
    private val pasta by lazy { File(Dados.pastaDados, "imagens").apply { mkdirs() } }

    fun naMemoria(url: String): ImageBitmap? = synchronized(memoria) { memoria[url] }

    private fun nomeArquivo(url: String) =
        MessageDigest.getInstance("MD5").digest(url.toByteArray()).joinToString("") { "%02x".format(it) }

    suspend fun carregar(url: String): ImageBitmap? {
        if (url.isBlank() || url in falhas) return null
        naMemoria(url)?.let { return it }
        return withContext(Dispatchers.IO) {
            limite.withPermit {
                try {
                    val arq = File(pasta, nomeArquivo(url))
                    val bytes = if (arq.exists() && arq.length() > 0) arq.readBytes() else {
                        val c = URL(url).openConnection() as HttpURLConnection
                        c.connectTimeout = 10_000
                        c.readTimeout = 15_000
                        c.instanceFollowRedirects = true
                        c.setRequestProperty("User-Agent", AGENTE)
                        try {
                            if (c.responseCode !in 200..299) throw java.io.IOException("HTTP ${c.responseCode}")
                            c.inputStream.use { it.readBytes() }.also { if (it.size < 8_000_000) arq.writeBytes(it) }
                        } finally {
                            c.disconnect()
                        }
                    }
                    val img = SkiaImage.makeFromEncoded(bytes).toComposeImageBitmap()
                    synchronized(memoria) { memoria[url] = img }
                    img
                } catch (e: Throwable) {
                    falhas += url
                    null
                }
            }
        }
    }
}

@Composable
fun Carregando(texto: String) {
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        CircularProgressIndicator(color = Destaque)
        Spacer(Modifier.height(16.dp))
        Text(texto, color = TextoSuave, textAlign = TextAlign.Center)
    }
}

@Composable
fun MensagemErro(texto: String, onTentar: (() -> Unit)?) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text("Algo deu errado", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 20.sp)
        Spacer(Modifier.height(8.dp))
        Text(texto, color = TextoSuave, textAlign = TextAlign.Center)
        if (onTentar != null) {
            Spacer(Modifier.height(16.dp))
            Button(onClick = onTentar, modifier = Modifier.focavel(RoundedCornerShape(50))) { Text("Tentar de novo") }
        }
    }
}
