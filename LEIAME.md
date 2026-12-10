# NFS IPTV

Reprodutor de IPTV para Android (celular, tablet e TV Box / Android TV).

O app não traz canais: ele reproduz a lista do seu provedor.

- **Xtream Codes**: servidor, usuário e senha (ao vivo, filmes e séries)
- **Link M3U** ou **arquivo M3U**
- Categorias, busca, favoritos (estrela ou segurar o item)
- Reprodutor com troca de canal (setas na tela, cima/baixo ou CH+/CH- no controle), reconexão automática, áudio e legendas

## Gerar o APK

O workflow **Gerar APK** roda a cada envio de código e gera o artefato **NFS-IPTV-apk**.

## Versão para Windows

A pasta `windows/` tem o NFS IPTV para Windows (mesmas listas Xtream/M3U, ao vivo, filmes, séries, favoritos e os modos de tela Preencher, Esticar e Ajustar). O vídeo usa o motor do VLC, que já vai dentro do instalador.

O workflow **Gerar instalador Windows** cria o arquivo `NFS-IPTV-Windows-1.0.0.exe` (artefato `NFS-IPTV-windows`).

Atalhos no player: Espaço pausa · F ou duplo clique tela cheia · Z modo de tela · M sem som · ↑ ↓ trocam de canal (ao vivo) ou o volume (filmes) · ← → voltam/avançam 10 s · Esc volta.

## WF IPTV

O mesmo app com outro nome, ícone e cores (azul-marinho, azul e laranja do logotipo). Fica em `app/src/wf` (cores e logo em `Marca.kt`, ícones em `res`). O workflow **Gerar APK** gera os dois: `NFS-IPTV.apk` e `WF-IPTV.apk`. Os dois podem ficar instalados juntos no mesmo aparelho.
