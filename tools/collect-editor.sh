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
echo 'Observações digitadas ao encerrar ou avaliar cada etapa serão salvas. Evite dados pessoais.'
for i in 1 2 3; do
    case $i in
        1) echo 'ChatGPT, campo vazio. Cole pelo cartão do clipboard do Gboard. Desfaça e refaça.';;
        2) echo 'ChatGPT, campo vazio. Use o botão Colar da barra de edição. Desfaça e refaça.';;
        3) echo 'MiXplorer, arquivo descartável com duas linhas. Selecionar tudo, Copiar, Recortar, Colar. Pare se a seleção falhar.';;
    esac
    read -r -p "Etapa $i. Enter para começar. "
    stamp=$(su -c 'date +%s.%N')
    IFS= read -r -p 'Volte ao Termux. Observações opcionais e Enter para encerrar. ' note
    su -c "logcat -b main -d -t '$stamp' -v raw CommunityEdit:D '*:S'" |
        awk '/^(action|start|selection|route|effect|selectionEffect|snapshot|paste|journal)=/{print}' > "$tmp/$i.log"
    if ! grep -qE '^(action|paste)=' "$tmp/$i.log"; then echo 'Sem registro de ação nesta etapa.'; fi
    IFS= read -r -p 'Resultado (s/n/p, Enter se incerto) ou comentário livre. ' answer
    case "${answer,,}" in
        s|sim) result=s;;
        n|nao|não) result=n;;
        p|parcial) result=p;;
        *) result='?';;
    esac
    printf '%s\t%s\n' "$i" "$result" >> "$tmp/resultados.tsv"
    printf 'Etapa %s\nObservações: %s\nResposta: %s\n\n' "$i" "$note" "$answer" >> "$tmp/observacoes.txt"
    echo "Etapa $i salva. Resultado $result. Observações: $note | $answer"
done
tar -czf "$dir/$base.tar.gz" -C "$tmp" .
echo "$dir/$base.tar.gz"
