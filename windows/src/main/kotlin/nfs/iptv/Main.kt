package nfs.iptv

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.*
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.net.URI
import java.net.URL

/** Telas do programa, em pilha (Esc ou a seta Voltar volta para a anterior). */
sealed interface Rota {
    data object Listas : Rota
    class Navegar(val lista: Lista) : Rota {
        val estado = EstadoNavegar()
    }
    class Serie(val lista: Lista, val serie: Item) : Rota
    class Player(val fila: List<Item>, val indice: Int) : Rota
}

/** Guarda o que está aberto na tela da lista, para não perder ao voltar de uma série ou do player. */
class EstadoNavegar {
    var conteudo by mutableStateOf<Conteudo?>(null)
    var carregando by mutableStateOf(false)
    var erro by mutableStateOf<String?>(null)
    var secao by mutableStateOf(Secao.AO_VIVO)
    var categoria by mutableStateOf<String?>(null)
    var busca by mutableStateOf("")
}

const val CAT_FAVORITOS = "*favoritos"
const val CAT_TODOS = "*todos"

object Nav {
    val pilha = mutableStateListOf<Rota>(Rota.Listas)
    lateinit var janela: WindowState
    /** Lista M3U usada no teste automático (--teste arquivo.m3u). */
    var teste: Boolean = false
    var depurar: Boolean = false

    fun abrir(r: Rota) { pilha.add(r) }
    fun voltar() { if (pilha.size > 1) pilha.removeAt(pilha.lastIndex) }

    fun tocar(fila: List<Item>, indice: Int) {
        if (fila.isEmpty()) return
        pilha.add(Rota.Player(fila, indice.coerceIn(0, fila.lastIndex)))
    }

    var telaCheia: Boolean
        get() = janela.placement == WindowPlacement.Fullscreen
        set(v) { janela.placement = if (v) WindowPlacement.Fullscreen else WindowPlacement.Maximized }
}

fun main(args: Array<String>) {
    Dados.iniciar()
    // Teste automático: cria uma lista a partir de um arquivo .m3u e abre o primeiro canal
    val iTeste = args.indexOf("--teste")
    if (iTeste >= 0 && iTeste + 1 < args.size) {
        val f = File(args[iTeste + 1])
        val existente = Dados.listas.firstOrNull { it.arquivo == f.absolutePath }
        val lista = existente ?: Lista(Dados.novoId(), "Lista de teste", TipoLista.M3U_ARQUIVO, arquivo = f.absolutePath).also { Dados.salvarLista(it) }
        Dados.marcarUltima(lista)
        Nav.teste = true
        Nav.depurar = true
    }
    Dados.ultimaLista()?.let { Nav.pilha.add(Rota.Navegar(it)) }

    application {
        val estado = rememberWindowState(size = DpSize(1280.dp, 800.dp), placement = WindowPlacement.Maximized)
        Nav.janela = estado
        Window(
            onCloseRequest = { Motor.encerrar(); exitApplication() },
            title = "NFS IPTV",
            state = estado,
            icon = painterResource("icone.png"),
            onPreviewKeyEvent = { e -> tratarTecla(e) },
        ) {
            window.minimumSize = java.awt.Dimension(900, 600)
            TemaNFS {
                // Barra de rolagem clara e larga (a padrão é escura e some no fundo do programa)
                CompositionLocalProvider(
                    androidx.compose.foundation.LocalScrollbarStyle provides androidx.compose.foundation.ScrollbarStyle(
                        minimalHeight = 48.dp, thickness = 10.dp, shape = RoundedCornerShape(5.dp), hoverDurationMillis = 250,
                        unhoverColor = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.30f), hoverColor = Destaque,
                    )
                ) { App() }
            }
        }
    }
}

/** Teclas que valem em qualquer tela. As do player ficam em ControlesTeclado. */
private fun tratarTecla(e: KeyEvent): Boolean {
    val rota = Nav.pilha.last()
    if (rota is Rota.Player) return ControlesTeclado.tratar(e)
    if (e.type != KeyEventType.KeyDown) return false
    return when (e.key) {
        Key.Escape -> { if (Nav.pilha.size > 1 && rota !is Rota.Navegar) { Nav.voltar(); true } else false }
        Key.F11 -> { Nav.telaCheia = !Nav.telaCheia; true }
        else -> false
    }
}

@Composable
fun App() {
    Surface(color = Fundo, modifier = Modifier.fillMaxSize()) {
        // O player fica por cima, e a tela de baixo continua guardada (mesma categoria, mesma rolagem)
        val pilha = Nav.pilha
        val topo = pilha.last()
        val base = if (topo is Rota.Player) pilha.getOrNull(pilha.lastIndex - 1) else topo
        Box(Modifier.fillMaxSize()) {
            run {
                when (base) {
                    Rota.Listas, null -> TelaListas(onAbrir = { lista ->
                        Dados.marcarUltima(lista)
                        Nav.abrir(Rota.Navegar(lista))
                    })
                    is Rota.Navegar -> TelaNavegar(
                        rota = base,
                        onSerie = { Nav.abrir(Rota.Serie(base.lista, it)) },
                        onTrocarLista = {
                            Dados.marcarUltima(null)
                            Nav.pilha.clear()
                            Nav.pilha.add(Rota.Listas)
                        },
                    )
                    is Rota.Serie -> TelaSerie(base.lista, base.serie)
                    is Rota.Player -> Unit
                }
            }
            if (topo is Rota.Player) {
                key(topo) { TelaPlayer(topo) }
            }
        }
    }
}

// =============================================================================================
// Minhas listas
// =============================================================================================

@Composable
fun TelaListas(onAbrir: (Lista) -> Unit) {
    var adicionando by remember { mutableStateOf(false) }
    var excluindo by remember { mutableStateOf<Lista?>(null) }

    Column(Modifier.fillMaxSize().padding(28.dp)) {
        Logo(28.sp)
        Spacer(Modifier.height(24.dp))
        if (Dados.listas.isEmpty()) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(Icons.Filled.LiveTv, null, tint = Destaque, modifier = Modifier.size(80.dp))
                Spacer(Modifier.height(16.dp))
                Text("Bem-vindo ao NFS IPTV", fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Text(
                    "Adicione a lista do seu provedor para começar. Você pode entrar com o login Xtream Codes " +
                        "(servidor, usuário e senha) ou usar um link ou arquivo M3U.",
                    color = TextoSuave,
                    modifier = Modifier.widthIn(max = 560.dp),
                )
                Spacer(Modifier.height(24.dp))
                Button(onClick = { adicionando = true }, modifier = Modifier.focavel(RoundedCornerShape(50))) {
                    Icon(Icons.Filled.Add, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Adicionar lista")
                }
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Minhas listas", fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Button(onClick = { adicionando = true }, modifier = Modifier.focavel(RoundedCornerShape(50))) {
                    Icon(Icons.Filled.Add, null)
                    Spacer(Modifier.width(6.dp))
                    Text("Adicionar")
                }
            }
            Spacer(Modifier.height(12.dp))
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.widthIn(max = 900.dp)) {
                items(Dados.listas, key = { it.id }) { lista ->
                    Row(
                        Modifier.fillMaxWidth().focavel().background(Superficie, RoundedCornerShape(10.dp))
                            .clickable { onAbrir(lista) }.padding(start = 16.dp, top = 12.dp, bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            if (lista.tipo == TipoLista.XTREAM) Icons.Filled.Dns else Icons.Filled.PlaylistPlay,
                            null, tint = Destaque,
                        )
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(lista.nome, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                when (lista.tipo) {
                                    TipoLista.XTREAM -> "Xtream Codes · ${lista.usuario}"
                                    TipoLista.M3U_URL -> "Link M3U"
                                    TipoLista.M3U_ARQUIVO -> "Arquivo M3U"
                                },
                                color = TextoSuave, fontSize = 13.sp,
                            )
                        }
                        IconButton(onClick = { excluindo = lista }, modifier = Modifier.focavel(RoundedCornerShape(50))) {
                            Icon(Icons.Filled.Delete, "Excluir", tint = TextoSuave)
                        }
                    }
                }
            }
        }
    }

    if (adicionando) {
        DialogoNovaLista(
            onSalvar = { lista ->
                Dados.salvarLista(lista)
                adicionando = false
                onAbrir(lista)
            },
            onCancelar = { adicionando = false },
        )
    }
    excluindo?.let { lista ->
        AlertDialog(
            onDismissRequest = { excluindo = null },
            title = { Text("Excluir lista?") },
            text = { Text("\"${lista.nome}\" e seus favoritos serão removidos deste computador.") },
            confirmButton = {
                Button(
                    onClick = { Dados.removerLista(lista); excluindo = null },
                    colors = ButtonDefaults.buttonColors(containerColor = Erro),
                ) { Text("Excluir") }
            },
            dismissButton = { TextButton(onClick = { excluindo = null }) { Text("Cancelar") } },
        )
    }
}

@Composable
fun DialogoNovaLista(onSalvar: (Lista) -> Unit, onCancelar: () -> Unit) {
    var tipo by remember { mutableStateOf(TipoLista.XTREAM) }
    var nome by remember { mutableStateOf("") }
    var servidor by remember { mutableStateOf("") }
    var usuario by remember { mutableStateOf("") }
    var senha by remember { mutableStateOf("") }
    var link by remember { mutableStateOf("") }
    var arquivo by remember { mutableStateOf<File?>(null) }
    var nomeArquivo by remember { mutableStateOf("") }
    var aviso by remember { mutableStateOf<String?>(null) }

    fun escolherArquivo() {
        val d = FileDialog(null as Frame?, "Escolher lista M3U", FileDialog.LOAD)
        d.isVisible = true
        val nomeEscolhido = d.file ?: return
        try {
            val origem = File(d.directory, nomeEscolhido)
            val destino = File(Dados.pastaDados, "m3u-${System.currentTimeMillis()}.m3u")
            origem.copyTo(destino, overwrite = true)
            arquivo?.delete()
            arquivo = destino
            nomeArquivo = nomeEscolhido
            aviso = null
        } catch (e: Exception) {
            aviso = "Não foi possível ler o arquivo: ${e.message}"
        }
    }

    // Se colarem o link completo do Xtream (get.php?username=...&password=...), preenche usuário e senha.
    fun aproveitarLinkCompleto(texto: String) {
        try {
            val t = texto.trim()
            if (!t.contains("username=", ignoreCase = true) || !t.contains("password=", ignoreCase = true)) return
            val consulta = URI(t).rawQuery ?: return
            val partes = consulta.split('&').mapNotNull {
                val k = it.substringBefore('=', "")
                if (k.isEmpty()) null else k.lowercase() to java.net.URLDecoder.decode(it.substringAfter('='), "UTF-8")
            }.toMap()
            val usr = partes["username"]
            val pwd = partes["password"]
            if (!usr.isNullOrBlank() && !pwd.isNullOrBlank()) {
                usuario = usr
                senha = pwd
            }
        } catch (e: Exception) {
            // endereço ainda incompleto enquanto a pessoa digita: ignora
        }
    }

    fun salvar() {
        val id = Dados.novoId()
        val lista = when (tipo) {
            TipoLista.XTREAM -> {
                if (servidor.isBlank() || usuario.isBlank() || senha.isBlank()) {
                    aviso = "Preencha servidor, usuário e senha."; return
                }
                val host = runCatching { URL(Repositorio.normalizarServidor(servidor)).host }.getOrNull()
                if (host.isNullOrBlank()) {
                    aviso = "Endereço do servidor inválido."; return
                }
                Lista(id, nome.trim().ifEmpty { host }, TipoLista.XTREAM, servidor.trim(), usuario.trim(), senha.trim())
            }
            TipoLista.M3U_URL -> {
                val l = link.trim()
                if (!l.startsWith("http://", true) && !l.startsWith("https://", true)) {
                    aviso = "Digite o link completo, começando com http:// ou https://"; return
                }
                Lista(id, nome.trim().ifEmpty { "Lista M3U" }, TipoLista.M3U_URL, url = l)
            }
            TipoLista.M3U_ARQUIVO -> {
                val f = arquivo ?: run { aviso = "Escolha o arquivo da lista."; return }
                Lista(id, nome.trim().ifEmpty { nomeArquivo.substringBeforeLast('.').ifEmpty { "Lista M3U" } }, TipoLista.M3U_ARQUIVO, arquivo = f.absolutePath)
            }
        }
        onSalvar(lista)
    }

    AlertDialog(
        onDismissRequest = { arquivo?.delete(); onCancelar() },
        title = { Text("Adicionar lista") },
        text = {
            Column(Modifier.width(480.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(TipoLista.XTREAM to "Xtream", TipoLista.M3U_URL to "Link M3U", TipoLista.M3U_ARQUIVO to "Arquivo").forEach { (t, rotulo) ->
                        FilterChip(
                            selected = tipo == t,
                            onClick = { tipo = t; aviso = null },
                            label = { Text(rotulo) },
                            modifier = Modifier.focavel(RoundedCornerShape(8.dp)),
                        )
                    }
                }
                OutlinedTextField(
                    value = nome, onValueChange = { nome = it },
                    label = { Text("Nome da lista (opcional)") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                when (tipo) {
                    TipoLista.XTREAM -> {
                        OutlinedTextField(
                            value = servidor, onValueChange = { servidor = it; aproveitarLinkCompleto(it) },
                            label = { Text("Servidor") }, placeholder = { Text("http://exemplo.com:8080") },
                            singleLine = true, modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = usuario, onValueChange = { usuario = it },
                            label = { Text("Usuário") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = senha, onValueChange = { senha = it },
                            label = { Text("Senha") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                            visualTransformation = PasswordVisualTransformation(),
                        )
                    }
                    TipoLista.M3U_URL -> {
                        OutlinedTextField(
                            value = link, onValueChange = { link = it },
                            label = { Text("Link da lista M3U") }, placeholder = { Text("http://...") },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    TipoLista.M3U_ARQUIVO -> {
                        OutlinedButton(
                            onClick = { escolherArquivo() },
                            modifier = Modifier.fillMaxWidth().focavel(RoundedCornerShape(50)),
                        ) {
                            Icon(Icons.Filled.FolderOpen, null)
                            Spacer(Modifier.width(8.dp))
                            Text(if (arquivo == null) "Escolher arquivo .m3u" else nomeArquivo, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                aviso?.let { Text(it, color = Erro) }
            }
        },
        confirmButton = {
            Button(onClick = { salvar() }, modifier = Modifier.focavel(RoundedCornerShape(50))) { Text("Salvar") }
        },
        dismissButton = {
            TextButton(onClick = { arquivo?.delete(); onCancelar() }) { Text("Cancelar") }
        },
    )
}
