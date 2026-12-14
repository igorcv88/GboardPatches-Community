#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail
dir=/storage/emulated/0/Download
base="GboardEdit-$(date +%Y%m%d-%H%M%S)"
tmp=$(mktemp -d)
tag=log.tag.CommunityEdit
old=$(su -c "getprop $tag")
[[ "$old" =~ ^[A-Za-z0-9_]*$ ]] || exit 1
restore() { su -c "setprop $tag '$old'" || echo "Falha ao restaurar $tag"; rm -rf -- "$tmp"; }
trap restore EXIT
trap 'exit 130' INT TERM HUP
su -c "setprop $tag DEBUG"
echo 'Copie uma palavra descartável antes de começar. Não envie mensagens nem salve o arquivo.'
for i in 1 2 3; do
    case $i in
        1) echo 'ChatGPT, campo vazio. Cole pelo cartão do clipboard do Gboard. Desfaça e refaça.';;
        2) echo 'ChatGPT, campo vazio. Use o botão Colar da barra de edição. Desfaça e refaça.';;
        3) echo 'MiXplorer, arquivo descartável com duas linhas. Selecionar tudo, Copiar, Recortar, Colar. Pare se a seleção falhar.';;
    esac
    read -r -p "Etapa $i. Enter para começar. "
    stamp=$(su -c 'date +%s.%N')
    read -r -p 'Faça o teste e volte ao Termux. Enter para encerrar. '
    su -c "logcat -b main -d -t '$stamp' -v raw CommunityEdit:D '*:S'" |
        awk '/^(action|start|selection|route|effect|selectionEffect|snapshot|paste|journal)=/{print}' > "$tmp/$i.log"
    if ! grep -qE '^(action|paste)=' "$tmp/$i.log"; then echo 'Sem registro de ação nesta etapa.'; fi
    while true; do
        read -r -p 'Funcionou por completo? s/n/p (parcial) ou Enter se incerto. ' result
        case "$result" in s|n|p|'') break;; esac
    done
    printf '%s\t%s\n' "$i" "${result:-?}" >> "$tmp/resultados.tsv"
done
tar -czf "$dir/$base.tar.gz" -C "$tmp" .
echo "$dir/$base.tar.gz"
