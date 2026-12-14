# Revisão da migração arm64

A base é a main 5c74ebba. O PR #45, 8a01b56, CI #84, continua como referência para reconstruir a versão anterior. A referência upstream usada para os contratos é b699763b. O único APK de entrada aceito nesta revisão é 18.8.3.1022711984-release-arm64-v8a, SHA-256 d328f3d6a73651af9db543ae278123da9f35ff481d7dafb83cdd82b4ac092f3b.

## Antes de instalar

1. Ativar e testar um segundo teclado. Manter o APK modificado anterior com todos os splits instalados, a exportação da chave Morphe protegida por senha e as opções usadas ao aplicar os patches. Guardar cópias cifradas fora do celular. Nunca colocar esses arquivos ou o clipboard em logs, issues ou CI.
2. Exportar as preferências Community, os arquivos PB/XML de flags e o dicionário pessoal. Registrar contagens e criar itens sintéticos distintos no clipboard, incluindo um fixado, imagem e item recente, com TTL conhecido. O JSON de preferências não cobre bancos, mídia ou modelos pessoais.
3. Com o outro teclado ativo e o usuário desbloqueado, parar o pacote modificado. Com a ferramenta de backup root de confiança do aparelho, capturar os dados privados CE e DE do pacote, mídia própria, bancos e arquivos auxiliares WAL/SHM no mesmo estado. Conservar também o snapshot anterior à primeira abertura. Conferir integridade e testar a recuperação de uma cópia isolada com a versão antiga antes de depender dela. Chaves Android Keystore podem não ser exportáveis. Sem recuperação demonstrada, usar perfil de teste com dados sintéticos.
4. Aplicar o MPP ao original no Morphe com a mesma opção de renomeação e a mesma chave. Comparar os APKs modificados antigo e novo com apkanalyzer manifest application-id, apkanalyzer manifest version-code e apksigner verify --print-certs. Exigir mesmo applicationId, certificado SHA-256 idêntico, versão crescente e splits compatíveis. Cancelar se o instalador solicitar desinstalação ou limpeza. A assinatura Google do arquivo de entrada não identifica a instalação modificada.

## Validação física da primeira revisão

1. Atualizar por cima. Conferir teclado padrão, preferências, dados pessoais e clipboard na primeira abertura e após reiniciar. Comparar conteúdo dos itens sintéticos, ordem, identidade, fixação e abertura das imagens. O schema v5 nas duas versões não comprova a preservação.
2. No MiXplorer e em um editor Android, alternar favoritos e candidatos. Copiar seleção, colar Unicode e desfazer/refazer uma vez. Trocar de campo e confirmar que o histórico não atravessa sessões.
3. Buscar no painel nativo, selecionar, fixar, voltar ao teclado e conferir a expiração de recentes sem perda dos fixados. No Termux conferir a sugestão, a confirmação de múltiplas linhas e ausência de execução automática. Conferir exclusão de conteúdo sensível e modo incógnito.
4. Validar Web Clipboard em rede local de teste, encerrar o serviço e testar o vidro ao abrir, girar e alternar páginas. Conferir o ajuste nativo de tamanho dos emojis e o efeito de digitação rápida.

Em caso de falha, trocar o IME, parar o pacote e preservar a cópia inicial. Um MPP antigo não reverte a versão do APK nem migra dados para trás. Usar o procedimento de restauração já testado com APK anterior e snapshot correspondente, com proprietário e contextos SELinux corretos. Não sobrepor bancos antigos a um processo ativo ou restaurar bancos novos na versão anterior.

## Decisões de port

| Área | Decisão |
| --- | --- |
| #45 a4aa2ee, a3ea669 e ed29148 | Reaproveitar codec, proteção de acesso antes do desbloqueio e testes de limites. |
| #45 b3b1c94 | Preservar integração com a sessão. Substituir o catálogo antigo que lia uma matriz de pnu. O novo ActionDef.d contém wyx. |
| #45 8a01b56 | Manter dispatch das ações Community e roteamento de scripts pelo histórico, verificando o editor e os grupos separadamente. |
| Edição e clipboard | Preservar o journal e a conexão existentes. Validar o perfil e os caminhos exclusivos com validate_profile_dex.py, validate_clipboard_ui_bindings.py e validate_termux_clipboard_bindings.py contra o APK acima. |
| Flow Mode | A nova implementação observa a cadência de toques breves. Não distingue todas as teclas de controle. O efeito visual precisa de avaliação física. |
| Recursos retirados | Menu antigo e Quick Insert touchscreen encerrados. Tamanho dos emojis passa ao ajuste nativo, pendente de confirmação visual. |

A CI de importação do MPP não aplica patches ao APK nem comprova funcionamento no telefone.
