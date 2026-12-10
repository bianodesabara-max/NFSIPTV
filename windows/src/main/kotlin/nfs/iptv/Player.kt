package nfs.iptv

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sun.jna.NativeLibrary
import kotlinx.coroutines.delay
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo
import uk.co.caprica.vlcj.factory.MediaPlayerFactory
import uk.co.caprica.vlcj.factory.discovery.provider.DiscoveryDirectoryProvider
import uk.co.caprica.vlcj.player.base.MediaPlayer
import uk.co.caprica.vlcj.player.base.MediaPlayerEventAdapter
import uk.co.caprica.vlcj.player.embedded.EmbeddedMediaPlayer
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.BufferFormat
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.BufferFormatCallback
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.RenderCallback
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.format.RV32BufferFormat
import java.awt.Point
import java.awt.Toolkit
import java.awt.image.BufferedImage
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean
import java.util.prefs.Preferences
import javax.swing.SwingUtilities

// =============================================================================================
// Motor de vídeo (libVLC que vai dentro do instalador)
// =============================================================================================

/** Pasta com as DLLs do VLC que acompanham o programa (instalador). */
fun pastaVlc(): File? =
    System.getProperty("compose.application.resources.dir")?.let { File(it, "vlc") }?.takeIf { File(it, "libvlc.dll").exists() }

/** Faz o vlcj procurar primeiro o VLC embutido no programa (registrado em META-INF/services). */
class PastaVlcEmbutido : DiscoveryDirectoryProvider {
    override fun priority() = 1000
    override fun directories(): Array<String> = pastaVlc()?.let { arrayOf(it.absolutePath) } ?: emptyArray()
    override fun supported() = pastaVlc() != null
}

object Motor {
    private var fabrica: MediaPlayerFactory? = null
    var erro: String? = null
        private set

    fun fabrica(): MediaPlayerFactory? {
        fabrica?.let { return it }
        return try {
            pastaVlc()?.let {
                NativeLibrary.addSearchPath("libvlc", it.absolutePath)
                NativeLibrary.addSearchPath("libvlccore", it.absolutePath)
            }
            val args = mutableListOf("--no-video-title-show", "--no-snapshot-preview", "--network-caching=2000", "--http-reconnect")
            if (Nav.depurar) args += listOf("--file-logging", "--logfile=" + File(Dados.pastaDados, "vlc.log").absolutePath, "--log-verbose=1", "-vv")
            else args += "--quiet"
            MediaPlayerFactory(*args.toTypedArray()).also { fabrica = it }
        } catch (e: Throwable) {
            erro = "Não foi possível iniciar o motor de vídeo (${e.javaClass.simpleName}: ${e.message})."
            null
        }
    }

    fun encerrar() {
        runCatching { fabrica?.release() }
        fabrica = null
    }
}

/** Recebe os quadros do VLC e entrega como imagem para a tela (assim os botões ficam por cima do vídeo). */
class SuperficieVideo {
    val quadro = mutableStateOf<ImageBitmap?>(null)
    private var info: ImageInfo? = null
    private var largura = 0
    private var altura = 0
    private val buffers = arrayOfNulls<ByteArray>(2)
    private var atual = 0
    private val pendente = AtomicBoolean(false)
    private val bitmap = Bitmap()

    val formato = object : BufferFormatCallback {
        override fun getBufferFormat(sourceWidth: Int, sourceHeight: Int): BufferFormat {
            largura = sourceWidth
            altura = sourceHeight
            return RV32BufferFormat(sourceWidth, sourceHeight)
        }

        override fun allocatedBuffers(buffers: Array<out ByteBuffer>) {
            val tamanho = buffers[0].capacity()
            this@SuperficieVideo.buffers[0] = ByteArray(tamanho)
            this@SuperficieVideo.buffers[1] = ByteArray(tamanho)
            info = ImageInfo(largura, altura, ColorType.BGRA_8888, ColorAlphaType.OPAQUE)
        }
    }

    val desenho = object : RenderCallback {
        override fun display(mediaPlayer: MediaPlayer, nativeBuffers: Array<out ByteBuffer>, bufferFormat: BufferFormat) {
            if (pendente.get()) return // a tela ainda não desenhou o quadro anterior: pula este
            val destino = buffers[atual] ?: return
            val origem = nativeBuffers[0]
            origem.rewind()
            origem.get(destino, 0, minOf(destino.size, origem.remaining()))
            val inf = info ?: return
            val linha = bufferFormat.width * 4
            atual = 1 - atual
            pendente.set(true)
            SwingUtilities.invokeLater {
                try {
                    bitmap.installPixels(inf, destino, linha)
                    quadro.value = bitmap.asComposeImageBitmap()
                } finally {
                    pendente.set(false)
                }
            }
        }
    }

    fun limpar() { quadro.value = null }
}

// =============================================================================================
// Sessão de reprodução
// =============================================================================================

enum class ModoTela(val titulo: String, val escala: ContentScale) {
    PREENCHER("Preencher", ContentScale.Crop),
    ESTICAR("Esticar", ContentScale.FillBounds),
    AJUSTAR("Ajustar", ContentScale.Fit),
}

data class Faixa(val id: Int, val nome: String)

class SessaoPlayer(val fila: List<Item>, inicio: Int) {
    private val prefs = Preferences.userRoot().node("nfs-iptv")
    val superficie = SuperficieVideo()
    val mp: EmbeddedMediaPlayer? = Motor.fabrica()?.mediaPlayers()?.newEmbeddedMediaPlayer()

    var indice by mutableIntStateOf(inicio)
    var tocando by mutableStateOf(false)
    var carregando by mutableStateOf(true)
    var tempo by mutableLongStateOf(0L)
    var duracao by mutableLongStateOf(0L)
    var volume by mutableIntStateOf(prefs.getInt("volume", 100))
    var mudo by mutableStateOf(false)
    var erro by mutableStateOf<String?>(Motor.erro)
    var aviso by mutableStateOf<String?>(null)
    var modo by mutableStateOf(runCatching { ModoTela.valueOf(prefs.get("modoTela", "PREENCHER")) }.getOrDefault(ModoTela.PREENCHER))
    var audios by mutableStateOf<List<Faixa>>(emptyList())
    var legendas by mutableStateOf<List<Faixa>>(emptyList())
    var audioAtual by mutableIntStateOf(-1)
    var legendaAtual by mutableIntStateOf(-1)
    var ultimoMovimento by mutableLongStateOf(System.currentTimeMillis())

    private var tentativas = 0
    private var geracao = 0

    val atual: Item? get() = fila.getOrNull(indice)
    val aoVivo: Boolean get() = atual?.secao == Secao.AO_VIVO

    init {
        mp?.videoSurface()?.set(Motor.fabrica()!!.videoSurfaces().newVideoSurface(superficie.formato, superficie.desenho, true))
        mp?.events()?.addMediaPlayerEventListener(object : MediaPlayerEventAdapter() {
            override fun playing(mediaPlayer: MediaPlayer) = naTela {
                tocando = true; carregando = false; erro = null; aviso = null; tentativas = 0
                aplicarVolume()
            }
            override fun paused(mediaPlayer: MediaPlayer) = naTela { tocando = false }
            override fun stopped(mediaPlayer: MediaPlayer) = naTela { tocando = false }
            override fun buffering(mediaPlayer: MediaPlayer, newCache: Float) = naTela { carregando = newCache < 100f }
            override fun timeChanged(mediaPlayer: MediaPlayer, newTime: Long) = naTela { tempo = newTime }
            override fun lengthChanged(mediaPlayer: MediaPlayer, newLength: Long) = naTela { duracao = newLength }
            override fun elementaryStreamAdded(mediaPlayer: MediaPlayer, type: uk.co.caprica.vlcj.media.TrackType, id: Int) = naTela { lerFaixas() }
            override fun finished(mediaPlayer: MediaPlayer) {
                val g = geracao
                naTela {
                    if (g != geracao) return@naTela
                    if (aoVivo) reconectar("A transmissão parou.")
                    else if (indice < fila.lastIndex) trocar(1)
                    else { tocando = false; aviso = "Fim." }
                }
            }
            override fun error(mediaPlayer: MediaPlayer) {
                val g = geracao
                naTela { if (g == geracao) reconectar(null) }
            }
        })
    }

    private fun naTela(bloco: () -> Unit) = SwingUtilities.invokeLater(bloco)

    fun tocar() {
        val item = atual ?: return
        val p = mp ?: return
        geracao++
        erro = null
        tocando = false
        carregando = true
        tempo = 0
        duracao = 0
        audios = emptyList(); legendas = emptyList()
        superficie.limpar()
        val opcoes = buildList {
            add(":network-caching=${if (item.secao == Secao.AO_VIVO) 3000 else 2000}")
            add(":http-reconnect")
        }
        p.media().play(item.url, *opcoes.toTypedArray())
        mostrarControles()
    }

    private fun reconectar(motivo: String?) {
        if (aoVivo && tentativas < 3) {
            tentativas++
            aviso = "Reconectando… ($tentativas/3)"
            val g = geracao
            Thread {
                Thread.sleep(3_000)
                naTela { if (g == geracao) { tocar(); aviso = "Reconectando… ($tentativas/3)" } }
            }.apply { isDaemon = true }.start()
            return
        }
        aviso = null
        carregando = false
        tocando = false
        erro = (motivo?.let { "$it " } ?: "") +
            if (aoVivo) "Não foi possível reproduzir este canal. Ele pode estar fora do ar, ou sua assinatura atingiu o limite de telas."
            else "Não foi possível reproduzir este conteúdo. Confira sua internet ou tente mais tarde."
    }

    fun tentarDeNovo() { tentativas = 0; tocar() }

    fun trocar(delta: Int) {
        if (Nav.depurar) System.err.println("trocar $delta (fila ${fila.size}, indice $indice)")
        if (fila.size <= 1) return
        indice = (indice + delta).mod(fila.size)
        tentativas = 0
        aviso = null
        tocar()
    }

    fun alternarPausa() {
        val p = mp ?: return
        if (aoVivo && !tocando) { tocar(); return } // ao vivo: volta para o momento atual
        p.controls().pause()
        mostrarControles()
    }

    fun pular(ms: Long) {
        val p = mp ?: return
        if (aoVivo || duracao <= 0) return
        val novo = (tempo + ms).coerceIn(0, duracao - 1000)
        p.controls().setTime(novo)
        tempo = novo
        mostrarControles()
    }

    fun irPara(fracao: Float) {
        val p = mp ?: return
        if (duracao <= 0) return
        val novo = (duracao * fracao).toLong()
        p.controls().setTime(novo)
        tempo = novo
    }

    private fun aplicarVolume() {
        mp?.audio()?.setVolume(volume)
        mp?.audio()?.isMute = mudo
    }

    fun mudarVolume(v: Int) {
        volume = v.coerceIn(0, 150)
        mudo = false
        prefs.putInt("volume", volume)
        aplicarVolume()
        aviso = "Volume $volume%"
        limparAvisoDepois()
    }

    fun alternarMudo() {
        mudo = !mudo
        aplicarVolume()
        aviso = if (mudo) "Sem som" else "Volume $volume%"
        limparAvisoDepois()
    }

    fun trocarModo() {
        modo = ModoTela.entries[(modo.ordinal + 1) % ModoTela.entries.size]
        prefs.put("modoTela", modo.name)
        aviso = "Tela: ${modo.titulo}"
        limparAvisoDepois()
        mostrarControles()
    }

    private fun limparAvisoDepois() {
        val texto = aviso
        Thread {
            Thread.sleep(2_000)
            naTela { if (aviso == texto) aviso = null }
        }.apply { isDaemon = true }.start()
    }

    fun lerFaixas() {
        val p = mp ?: return
        audios = runCatching { p.audio().trackDescriptions().filter { it.id() >= 0 }.map { Faixa(it.id(), it.description()) } }.getOrDefault(emptyList())
        legendas = runCatching { p.subpictures().trackDescriptions().filter { it.id() >= 0 }.map { Faixa(it.id(), it.description()) } }.getOrDefault(emptyList())
        audioAtual = runCatching { p.audio().track() }.getOrDefault(-1)
        legendaAtual = runCatching { p.subpictures().track() }.getOrDefault(-1)
    }

    fun escolherAudio(id: Int) { mp?.audio()?.setTrack(id); audioAtual = id }
    fun escolherLegenda(id: Int) { mp?.subpictures()?.setTrack(id); legendaAtual = id }

    fun mostrarControles() { ultimoMovimento = System.currentTimeMillis() }

    fun liberar() {
        geracao++
        val p = mp ?: return
        Thread {
            runCatching { p.controls().stop() }
            runCatching { p.release() }
        }.start()
    }
}

/** Sessão aberta agora (para o teclado). */
object ControlesTeclado {
    var sessao: SessaoPlayer? = null

    fun tratar(e: KeyEvent): Boolean {
        val s = sessao ?: return false
        if (System.getProperty("nfs.debug") != null || Nav.depurar) System.err.println("tecla ${e.key} tipo=${e.type} awt=${(e.nativeKeyEvent as? java.awt.event.KeyEvent)?.keyCode}")
        if (e.type != KeyEventType.KeyDown) return false
        s.mostrarControles()
        // Compara pelo código da tecla (vale para as setas normais e as do teclado numérico)
        when (e.key.nativeKeyCode) {
            java.awt.event.KeyEvent.VK_ESCAPE, java.awt.event.KeyEvent.VK_BACK_SPACE -> { if (Nav.telaCheia) Nav.telaCheia = false else Nav.voltar() }
            java.awt.event.KeyEvent.VK_SPACE, java.awt.event.KeyEvent.VK_K -> s.alternarPausa()
            java.awt.event.KeyEvent.VK_F, java.awt.event.KeyEvent.VK_F11, java.awt.event.KeyEvent.VK_ENTER -> Nav.telaCheia = !Nav.telaCheia
            java.awt.event.KeyEvent.VK_UP, java.awt.event.KeyEvent.VK_KP_UP -> if (s.aoVivo) s.trocar(1) else s.mudarVolume(s.volume + 10)
            java.awt.event.KeyEvent.VK_DOWN, java.awt.event.KeyEvent.VK_KP_DOWN -> if (s.aoVivo) s.trocar(-1) else s.mudarVolume(s.volume - 10)
            java.awt.event.KeyEvent.VK_PAGE_UP -> s.trocar(1)
            java.awt.event.KeyEvent.VK_PAGE_DOWN -> s.trocar(-1)
            java.awt.event.KeyEvent.VK_RIGHT, java.awt.event.KeyEvent.VK_KP_RIGHT -> s.pular(10_000)
            java.awt.event.KeyEvent.VK_LEFT, java.awt.event.KeyEvent.VK_KP_LEFT -> s.pular(-10_000)
            java.awt.event.KeyEvent.VK_M -> s.alternarMudo()
            java.awt.event.KeyEvent.VK_Z -> s.trocarModo()
            java.awt.event.KeyEvent.VK_PLUS, java.awt.event.KeyEvent.VK_ADD, java.awt.event.KeyEvent.VK_EQUALS -> s.mudarVolume(s.volume + 10)
            java.awt.event.KeyEvent.VK_MINUS, java.awt.event.KeyEvent.VK_SUBTRACT -> s.mudarVolume(s.volume - 10)
            else -> return false
        }
        return true
    }
}

private fun hora(ms: Long): String {
    val t = (ms / 1000).coerceAtLeast(0)
    val h = t / 3600
    val m = (t % 3600) / 60
    val s = t % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}

private val cursorInvisivel by lazy {
    PointerIcon(Toolkit.getDefaultToolkit().createCustomCursor(BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB), Point(0, 0), "vazio"))
}

// =============================================================================================
// Tela do player
// =============================================================================================

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun TelaPlayer(rota: Rota.Player) {
    val s = remember { SessaoPlayer(rota.fila, rota.indice) }
    DisposableEffect(Unit) {
        ControlesTeclado.sessao = s
        s.tocar()
        onDispose {
            if (ControlesTeclado.sessao === s) ControlesTeclado.sessao = null
            s.liberar()
            if (Nav.telaCheia) Nav.telaCheia = false
        }
    }

    // Os controles somem 4 s depois do último movimento do mouse
    var agora by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var ultimaPosicao by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Unspecified) }
    LaunchedEffect(Unit) { while (true) { delay(500); agora = System.currentTimeMillis() } }
    val controles = agora - s.ultimoMovimento < 3_000 || s.erro != null || (!s.tocando && !s.carregando && !s.aoVivo)
    val item = s.atual
    val quadro by s.superficie.quadro

    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .onPointerEvent(PointerEventType.Move) { ev ->
                val p = ev.changes.firstOrNull()?.position ?: return@onPointerEvent
                val a = ultimaPosicao
                if (a == androidx.compose.ui.geometry.Offset.Unspecified || (p - a).getDistance() > 8f) {
                    ultimaPosicao = p
                    s.mostrarControles()
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = { Nav.telaCheia = !Nav.telaCheia },
                    onTap = { s.mostrarControles() },
                )
            }
            .then(if (controles) Modifier else Modifier.pointerHoverIcon(cursorInvisivel)),
    ) {
        quadro?.let { Image(it, null, contentScale = s.modo.escala, modifier = Modifier.fillMaxSize()) }

        if (s.carregando && s.erro == null) {
            CircularProgressIndicator(color = Destaque, modifier = Modifier.align(Alignment.Center).size(56.dp))
        }

        // ----- Topo: nome do canal / filme -----
        AnimatedVisibility(controles, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.TopStart).fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color(0xCC000000), Color.Transparent)))
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { if (Nav.telaCheia) Nav.telaCheia = false; Nav.voltar() }) {
                    Icon(Icons.Filled.ArrowBack, "Voltar", tint = Color.White)
                }
                Spacer(Modifier.width(8.dp))
                if (s.aoVivo) {
                    Text("${s.indice + 1}", color = Destaque, fontWeight = FontWeight.Bold, fontSize = 22.sp)
                    Spacer(Modifier.width(14.dp))
                }
                if (item != null && item.logo.isNotBlank()) {
                    Imagem(item.logo, item.nome, Modifier.size(width = 64.dp, height = 40.dp).clip(RoundedCornerShape(4.dp)), corte = false)
                    Spacer(Modifier.width(12.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(item?.nome ?: "", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (s.aoVivo && s.fila.size > 1) Text("Canal ${s.indice + 1} de ${s.fila.size}", color = TextoSuave, fontSize = 12.sp)
                }
                if (s.aoVivo) {
                    Box(Modifier.background(Erro, RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 2.dp)) {
                        Text("AO VIVO", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // ----- Setas para trocar de canal -----
        if (controles && s.aoVivo && s.fila.size > 1 && s.erro == null) {
            IconButton(
                onClick = { s.trocar(-1) },
                modifier = Modifier.align(Alignment.CenterStart).padding(20.dp).size(52.dp).background(Color(0x66000000), RoundedCornerShape(50)),
            ) { Icon(Icons.Filled.SkipPrevious, "Canal anterior", tint = Color.White) }
            IconButton(
                onClick = { s.trocar(1) },
                modifier = Modifier.align(Alignment.CenterEnd).padding(20.dp).size(52.dp).background(Color(0x66000000), RoundedCornerShape(50)),
            ) { Icon(Icons.Filled.SkipNext, "Próximo canal", tint = Color.White) }
        }

        // ----- Barra de baixo -----
        AnimatedVisibility(controles, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
            BarraControles(s)
        }

        s.aviso?.let {
            Text(
                it, color = Color.White,
                modifier = Modifier.align(Alignment.Center).padding(top = 120.dp)
                    .background(Color(0x99000000), RoundedCornerShape(8.dp)).padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }

        s.erro?.let { mensagem ->
            Column(
                Modifier.align(Alignment.Center).padding(24.dp).widthIn(max = 560.dp)
                    .background(Color(0xE6151B27), RoundedCornerShape(12.dp)).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(Icons.Filled.ErrorOutline, null, tint = Erro, modifier = Modifier.size(40.dp))
                Spacer(Modifier.height(10.dp))
                Text(mensagem, color = Color.White, textAlign = TextAlign.Center)
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (s.mp != null) Button(onClick = { s.tentarDeNovo() }) { Text("Tentar de novo") }
                    if (s.aoVivo && s.fila.size > 1) OutlinedButton(onClick = { s.trocar(1) }) { Text("Próximo canal") }
                    OutlinedButton(onClick = { Nav.voltar() }) { Text("Voltar") }
                }
            }
        }
    }
}

@Composable
private fun BarraControles(s: SessaoPlayer) {
    var menuAudio by remember { mutableStateOf(false) }
    var menuLegenda by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xDD000000))))
            .padding(start = 20.dp, end = 20.dp, top = 28.dp, bottom = 12.dp),
    ) {
        if (!s.aoVivo && s.duracao > 0) {
            var arrastando by remember { mutableStateOf<Float?>(null) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(hora(arrastando?.let { (it * s.duracao).toLong() } ?: s.tempo), color = Color.White, fontSize = 13.sp)
                Slider(
                    value = arrastando ?: (s.tempo.toFloat() / s.duracao).coerceIn(0f, 1f),
                    onValueChange = { arrastando = it; s.mostrarControles() },
                    onValueChangeFinished = { arrastando?.let { s.irPara(it) }; arrastando = null },
                    colors = SliderDefaults.colors(thumbColor = Destaque, activeTrackColor = Destaque),
                    modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
                )
                Text(hora(s.duracao), color = Color.White, fontSize = 13.sp)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (s.fila.size > 1) {
                IconButton(onClick = { s.trocar(-1) }) { Icon(Icons.Filled.SkipPrevious, if (s.aoVivo) "Canal anterior" else "Anterior", tint = Color.White) }
            }
            if (!s.aoVivo) IconButton(onClick = { s.pular(-10_000) }) { Icon(Icons.Filled.Replay10, "Voltar 10 segundos", tint = Color.White) }
            IconButton(onClick = { s.alternarPausa() }, modifier = Modifier.size(52.dp)) {
                Icon(if (s.tocando) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (s.tocando) "Pausar" else "Tocar", tint = Color.White, modifier = Modifier.size(36.dp))
            }
            if (!s.aoVivo) IconButton(onClick = { s.pular(10_000) }) { Icon(Icons.Filled.Forward10, "Avançar 10 segundos", tint = Color.White) }
            if (s.fila.size > 1) {
                IconButton(onClick = { s.trocar(1) }) { Icon(Icons.Filled.SkipNext, if (s.aoVivo) "Próximo canal" else "Próximo", tint = Color.White) }
            }
            Spacer(Modifier.width(12.dp))
            IconButton(onClick = { s.alternarMudo() }) {
                Icon(if (s.mudo || s.volume == 0) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp, "Som", tint = Color.White)
            }
            Slider(
                value = if (s.mudo) 0f else s.volume.toFloat(),
                onValueChange = { s.mudarVolume(it.toInt()); s.mostrarControles() },
                valueRange = 0f..150f,
                colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.White),
                modifier = Modifier.width(140.dp),
            )
            Spacer(Modifier.weight(1f))

            // Áudio (idioma) e legendas
            if (s.audios.size > 1) {
                Box {
                    TextButton(onClick = { s.lerFaixas(); menuAudio = true }) {
                        Icon(Icons.Filled.Audiotrack, null, tint = Color.White); Spacer(Modifier.width(6.dp)); Text("Áudio", color = Color.White)
                    }
                    DropdownMenu(menuAudio, onDismissRequest = { menuAudio = false }) {
                        s.audios.forEach { f ->
                            DropdownMenuItem(
                                text = { Text(f.nome) },
                                leadingIcon = { if (f.id == s.audioAtual) Icon(Icons.Filled.Check, null) },
                                onClick = { s.escolherAudio(f.id); menuAudio = false },
                            )
                        }
                    }
                }
            }
            if (s.legendas.isNotEmpty()) {
                Box {
                    TextButton(onClick = { s.lerFaixas(); menuLegenda = true }) {
                        Icon(Icons.Filled.Subtitles, null, tint = Color.White); Spacer(Modifier.width(6.dp)); Text("Legendas", color = Color.White)
                    }
                    DropdownMenu(menuLegenda, onDismissRequest = { menuLegenda = false }) {
                        DropdownMenuItem(
                            text = { Text("Desligadas") },
                            leadingIcon = { if (s.legendaAtual < 0) Icon(Icons.Filled.Check, null) },
                            onClick = { s.escolherLegenda(-1); menuLegenda = false },
                        )
                        s.legendas.forEach { f ->
                            DropdownMenuItem(
                                text = { Text(f.nome) },
                                leadingIcon = { if (f.id == s.legendaAtual) Icon(Icons.Filled.Check, null) },
                                onClick = { s.escolherLegenda(f.id); menuLegenda = false },
                            )
                        }
                    }
                }
            }
            var menuAtalhos by remember { mutableStateOf(false) }
            Box {
                IconButton(onClick = { menuAtalhos = true }) { Icon(Icons.Filled.Keyboard, "Atalhos do teclado", tint = Color.White) }
                DropdownMenu(menuAtalhos, onDismissRequest = { menuAtalhos = false }) {
                    listOf(
                        "Espaço" to "pausar",
                        "F ou duplo clique" to "tela cheia",
                        "Z" to "modo de tela",
                        "M" to "sem som",
                        "↑ ↓" to if (s.aoVivo) "trocar de canal" else "volume",
                        "← →" to "voltar / avançar 10 s",
                        "Esc" to "voltar",
                    ).forEach { (t, o) ->
                        DropdownMenuItem(text = { Text("$t  —  $o") }, onClick = { menuAtalhos = false })
                    }
                }
            }
            TextButton(onClick = { s.trocarModo() }) {
                Icon(Icons.Filled.AspectRatio, null, tint = Color.White); Spacer(Modifier.width(6.dp)); Text(s.modo.titulo, color = Color.White)
            }
            IconButton(onClick = { Nav.telaCheia = !Nav.telaCheia }) {
                Icon(if (Nav.telaCheia) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen, "Tela cheia", tint = Color.White)
            }
        }
    }
}
