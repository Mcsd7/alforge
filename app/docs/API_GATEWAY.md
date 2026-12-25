# Claude Code com provedores de API

OFFTEC inicia o binario oficial do Claude Code dentro do ambiente Linux. O gateway Node local traduz a API Anthropic Messages para o provedor ativo: Gemini ou API OpenAI-compativel, selecionado em API Providers. Configuracao e modelo ficam salvos; a chave fica cifrada no Android Keystore e e passada ao processo via ambiente, nunca como argumento nem em logs. O gateway escuta apenas em `127.0.0.1` e exige um token local aleatorio.

O binario do Claude Code nao e alterado. O uso de modelos que nao sejam Claude por gateway nao e suportado oficialmente pela Anthropic e pode deixar de funcionar se o protocolo mudar. Provedores podem limitar ou encerrar cotas gratuitas. A qualidade e o raciocinio dependem do modelo selecionado. Sem chave salva, abra API Providers, cole uma chave gratuita Gemini ou compativel e escolha o provedor/modelo.

Seguranca e transporte: o app grava chave/token num arquivo privado do rootfs com modo 0600; o gateway lê a configuração na inicialização e o shell remove o arquivo após confirmar a porta. As credenciais não ficam no ambiente persistente do processo gateway. URLs base HTTP remotas são bloqueadas com chave; HTTP em loopback é permitido para mocks locais. HTTP externo deve usar HTTPS. A tradução SSE atualmente coleta a resposta do provedor antes de emitir os eventos Anthropic; portanto, o streaming é compatível no formato, mas não transmite tokens em tempo real. Chamadas upstream têm timeout de 900 segundos para permitir tarefas longas.

## Gemini 3 e assinaturas de pensamento

O modelo Gemini padrão é `gemini-3.1-flash-lite`. Cada `thoughtSignature` devolvida em `functionCall` é mantida junto ao `tool_use` correspondente e reenviada sem alteração no histórico `model`; chamadas paralelas mantêm assinaturas distintas. Partes `thought:true` não são expostas ao Claude, mas sua assinatura é capturada para associar à chamada subsequente. O gateway mantém associação em memória por ID e por nome+argumentos. Quando o histórico chega sem assinatura (por exemplo, após reiniciar o gateway), aplica o marcador de compatibilidade documentado pelo Google para rastros sintéticos ou migrados, `context_engineering_is_the_way_to_go`; ele pode reduzir a qualidade do raciocínio e não substitui a assinatura original.

Respostas 429 repetem internamente a chamada conforme `Retry-After` ou `error.details[].retryDelay`, com espera total limitada a 60 segundos. Ao esgotar o limite, retorna mensagem curta em português com código HTTP; respostas upstream não 2xx não incluem o JSON bruto do provedor.

O rootfs recebe `/tmp` com modo 01777 (sticky bit), e os temporários internos do PRoot usam diretório privado do app. Isso evita diretório world-writable sem sticky para sockets entre sessões.
# Planos gratuitos e contexto

Os modelos listados no app são presets para facilitar a configuração; disponibilidade, limites, elegibilidade gratuita e cotas mudam por conta, região e política do provedor. Não há cota numérica garantida. O gateway mantém as instruções de sistema e as definições de ferramentas do Claude ao traduzir as requisições; isso preserva compatibilidade, mas pode consumir contexto/tokens significativo.

## Providers 2.0.2

A tela principal mostra Gemini, Groq, NVIDIA NIM e Inferway (Qwen sem censura: Qwen4 35B-A3B gratis com cota diaria, Qwen3.8 27B pago rotulado; validacao por GET /models sem gastar cota; rotacao nunca cai no modelo pago), com URLs oficiais e modelos predefinidos. O fluxo salva a chave, valida o endpoint de modelos e ativa o modelo escolhido. A tela não exige URL nem digitação de modelo; customização manual é avançada. Chaves das preferências antigas `provider0/1/2` são copiadas para os IDs estáveis `groq/gemini/nvidia` sem apagar a origem durante a migração.

429 tenta primeiro os modelos configurados para o mesmo provedor (presets do app; `OFFTEC_PROVIDER_MODELS` ou `models` no arquivo de configuração pode sobrescrever a lista), respeitando Retry-After e teto de 60 s. 5xx usa backoff exponencial com jitter. Chamadas upstream são serializadas com intervalo mínimo de 250 ms. Gemini usa thinking baixo e repete uma chamada 400 sem `thinkingConfig` quando o provedor não reconhece o campo. Saída é limitada a 2048 tokens (768 após um 400 de contexto grande); se ainda exceder, retorna orientação curta. `count_tokens` estima localmente sem chamada externa.

Em Gemini, cada assinatura de tool call é persistida no arquivo privado `.offtec-signatures.json` do rootfs (LRU limitado a 512 registros, escrita atômica) para sobreviver à reinicialização do gateway. O marcador de compatibilidade só é usado se o histórico não tiver assinatura nem registro. Erros 429/404/5xx rotacionam de imediato para o próximo modelo; o backoff é entre rodadas completas. O cancelamento da resposta encerra a chamada upstream.


## Orcamento e modo enxuto 2.0.4

O gateway estima o tamanho do pedido traduzido com `ceil(chars/4)` sobre JSON (aproximacao local, nao tokenizer do provedor). `OFFTEC_TOKEN_BUDGET` sobrescreve o alvo de entrada em tokens. Groq usa alvo interno de 6.000 tokens de entrada e no maximo 1.000 de saida (pedido+saida perto de 7.000); e uma margem conservadora para o plano gratuito, nao um limite publicado garantido. O contexto/TPM efetivo varia por modelo e conta. NVIDIA NIM usa alvo interno conservador de 6.000 de entrada e ate 1.000 de saida; nao e numero oficial NVIDIA. Gemini usa limiar de 100.000 tokens e so reduz antes do envio acima dele ou depois de erro de contexto; nao representa limite oficial Gemini.

O slimming progressivo mantem todos os nomes de ferramentas, parametros, tipos, required, enum e items. Os niveis removem metadados de schema (description/examples/default/title), encurtam descricoes de ferramentas para 240/120/60 caracteres, compactam/truncam somente system prompt longo preservando inicio e fim e mantem as 12 mensagens recentes, descartando historico antigo. Chamadas recentes e assinaturas `thought_signature` continuam no historico. O maximo de saida cai para 768 ou 512 tokens conforme o nivel. Erros 400/413 reconhecidos como contexto grande avançam os niveis. Se nenhum couber, a mensagem final indica limite gratuito e sugere Gemini ou modelo com contexto maior.

## Auditoria da comunicacao Claude Code <-> gateway (2026-12-23)

Captura real (Claude Code 2.1.357, `claude -p "oi"` contra mock Anthropic local):
1 chamada `POST /v1/messages?beta=true` de 49.780 bytes (~12,5 mil tokens estimados):
system 7.369 B (3 blocos com cache_control), tools 31.343 B (12 ferramentas;
descricoes 18.258 B, schemas 12.231 B), messages 10.395 B, `max_tokens: 128000`,
`thinking: {type: adaptive}`, `context_management`, `output_config`, `stream: true`,
headers `anthropic-beta`/`anthropic-version`/`x-claude-code-session-id`. Nenhuma
chamada count_tokens/models nessa execucao. Conclusao: so a entrada inicial ja
estoura orcamentos de tier gratuito tipo Groq; o modo enxuto e obrigatorio, nao opcional.

O gateway nunca repassa campos Anthropic (cache_control, context_management,
output_config, thinking adaptativo, metadata) aos provedores e sempre capa
max_tokens (128000 nunca sai). count_tokens estima system+tools+messages.

Matriz (orcamentos sao alvos internos conservadores, nao limites oficiais):
| Provedor | Formato | Orcamento entrada | Adaptacao |
|---|---|---|---|
| Gemini | generateContent/streamGenerateContent | limiar 100.000 tok | slim acima do limiar/erro, thought_signature preservada/persistida, thinking baixo |
| Groq | OpenAI chat/completions | 6.000 tok + saida <=1.000 | slim progressivo ate ~24 KB, rotacao de modelos no 429/404, pacing |
| NVIDIA NIM | OpenAI chat/completions | 6.000 tok + saida <=1.000 | idem Groq |
| Inferway | OpenAI chat/completions | limiar 100.000 tok, piso saida 2048 | Qwen4 gratis padrao; Qwen3.8 pago so se escolhido, rotacao nunca cai nele; 402 saldo/cota claro |

Slim fortalecido (auditoria): nivel>=3 system <=3.500 chars e blocos longos de
mensagens truncados (ultima mensagem do usuario preservada); nivel 4 historico
das ultimas 6 mensagens sem orfanar tool_result; imagens viram texto no modo
enxuto. Fixture de tamanho real (~50 KB) enxuta para ~21,7 KB nos tres formatos
(tests/gateway/audit.test.js). E2E real: Claude Code via proot+qemu -> gateway ->
mock Groq rejeitando >24 KB: upstream de 23.886 B aceito, ferramenta Write criou
o arquivo e a resposta final voltou ao terminal.
