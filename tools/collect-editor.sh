#!/data/data/com.termux/files/usr/bin/bash
set -eu
dir=/storage/emulated/0/Download
out="$dir/GboardEdit-$(date +%Y%m%d-%H%M%S).log"
tag=log.tag.CommunityEdit
old=$(su -c "getprop $tag")
[[ "$old" =~ ^[A-Za-z0-9_]*$ ]] || exit 1
restore() { su -c "setprop $tag '$old'" || echo "Falha ao restaurar $tag"; }
trap restore EXIT
trap 'exit 130' INT TERM HUP
su -c "setprop $tag DEBUG"
echo 'Use só texto descartável. Não envie mensagens nem salve o arquivo.'
for app in 'Chrome ou bloco de notas' 'ChatGPT' 'MiXplorer (arquivo descartável)'; do
    echo "$app"
    echo 'Digite duas palavras. Toque uma vez em Desfazer, Refazer, Selecionar tudo, Copiar, Recortar e Colar.'
    echo 'Volte ao Termux e pressione Enter ao terminar esta etapa.'
    stamp=$(su -c 'date +%s.%N')
    read -r _
    echo "=== $app ===" >> "$out"
    su -c "logcat -b main -d -t '$stamp' -v raw CommunityEdit:D '*:S'" |
        grep -E '^(action=|start=|selection=|route=|effect=|selectionEffect=|snapshot=)' >> "$out" || :
done
echo "$out"
grep -q '^action=' "$out" || echo 'Nenhuma ação registrada. Confira o build, o acesso root e a ativação das ações.'
