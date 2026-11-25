# Interoperabilidade TCP/JSON

A aplicação usa a versão 2.9.2 do [AsyncAPI oficial](asyncapi.yaml).

```text
Formato oficial: TCP → JSON → UTF-8 → 1 objeto JSON por linha → saída LF
Compatibilidade de entrada do servidor: UTF-8 + LF ou UTF-8 + CRLF
Saída do cliente e do servidor: sempre UTF-8 + LF
```

## Recepção e limite

O servidor lê até LF e conta todos os bytes antes de aplicar compatibilidade.
O limite de requisição é **8192 bytes incluindo LF**. Em CRLF, o CR também conta. Respostas são lidas até LF e podem exceder 8192 bytes.
Após validar o tamanho e decodificar UTF-8 estritamente, remove somente **um CR
terminal**, antes de chamar o parser JSON. O cliente continua usando o formato
canônico; essa tolerância foi adicionada somente à recepção do servidor.

CR interno e CR terminal repetido continuam inválidos. Um LF interno delimita
outra linha: os fragmentos são avaliados separadamente, sem remontar JSON
multilinha. Duas mensagens completas em linhas distintas são duas requisições;
dois JSONs na mesma linha são inválidos. Chaves duplicadas, JSON não objeto,
JSON truncado, comentários, conteúdo excedente e tipos incorretos continuam
rejeitados. Gson permanece em modo estrito.

```text
TCP bytes → framing/limite → UTF-8 estrito → remover um CR terminal
          → JSON estrito → contrato → regra de negócio
```

Não há trim de e-mail, senha ou horário, conversão automática de maiúsculas,
remoção de acentos ou correção de JSON. Por exemplo, `"password":"senha123 "`,
`"email":" admin@admin.com"` e `"end_time":"08:20 "` continuam inválidos.
Na versão 2.9.2, `resources`, `topic`, nomes de usuário e nomes de sala seguem as expressões regulares do contrato e rejeitam acentos.

## Charset e clientes Windows

`println()` usa o separador de linhas da plataforma, normalmente CRLF no
Windows e LF no Linux. O servidor aceita ambos; nossa emissão de rede escreve
LF explicitamente, inclusive no Windows.

`getBytes()` e `InputStreamReader(stream)` sem charset explícito podem usar o
padrão da JVM, que depende da versão/configuração. Em alguns ambientes pode ser
Windows-1252, em outros UTF-8. UTF-8 representa caracteres acentuados com múltiplos
bytes; Windows-1252 geralmente usa um byte para esses caracteres. Por exemplo,
`ç` é `C3 A7` em UTF-8 e `E7` em Windows-1252. Misturar as codificações causa
rejeição ou texto corrompido.

**Não foi implementado fallback Cp1252.** Após falha de UTF-8 estrito, não é
possível distinguir com segurança um cliente legado de bytes UTF-8 corrompidos
sem informação explícita do emissor. O servidor rejeita com
`error / 400 / Requisicao invalida`, mantém a conexão e registra UTF-8 inválido.
Não há detecção automática, substituição de caracteres ou resposta em Cp1252.

Exemplo correto de envio (o exemplo omite a checagem de tamanho):

```java
saida.write((json + "\n").getBytes(StandardCharsets.UTF_8));
saida.flush();
```

Evitar no transporte:

```java
writer.println(json); // Separador da plataforma; não garante LF.
json.getBytes(); // Charset padrão da JVM.
new InputStreamReader(socket.getInputStream()); // Charset padrão da JVM.
```

Readers/writers usados na rede devem declarar `StandardCharsets.UTF_8`; para
recepção estrita, também configurar o decoder para `CodingErrorAction.REPORT`,
como faz `Protocolo.Linha.texto()`.

## Diagnóstico e testes

Os logs incluem a origem e distinguem `[compat] framing CRLF aceito`,
`[protocolo] JSON invalido ou CR/LF inesperado`, `[protocolo] [UTF-8 invalido; Base64]`
e `[protocolo] [linha acima de 8192 bytes; prefixo Base64]`. A mensagem de CRLF
indica apenas o reconhecimento do terminador; o JSON e o contrato ainda podem
ser rejeitados. Os logs completos de requisição/resposta e as representações
Base64 preexistentes foram preservados. Os novos diagnósticos não incluem
valores de campos nem detalhes de exceções. Os painéis gráficos mostram o tráfego com senha, hash, salt e token ocultos.

`TesteComunicacao`, já integrado a `./testar.sh`, `testar.ps1` e `ant test`,
exercita sockets reais, LF/CRLF, limite com CR e UTF-8 multibyte, erros e
recuperação da conexão, mensagens sequenciais, rejeição de recursos com acentos
e bytes canônicos de saída. Um cliente Java em outra JVM, iniciada com
`-Dline.separator=\r\n`, chama `writer.println(json)` para reproduzir o Windows
também no Linux. A bateria usa somente `build/ep1-teste.json`, protegido pelo
lock de testes; não acessa o banco principal. Veja também o
[roteiro entre grupos](TESTES_MANUAIS_EP2.md#teste-de-interoperabilidade-entre-grupos).
