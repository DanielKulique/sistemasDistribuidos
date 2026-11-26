# Conformidade com o protocolo 2.11.0

## Contrato e implementação

O protocolo **2.11.0** foi publicado em **26/11/2026**, no commit `8be511bd87f185a8e26f0d1577d002aadde997f3`. O YAML local é idêntico ao publicado e à fonte fixada. Seu SHA-256 é `4ac884c4ea62ff68ce612bb8ce4030e40c1c497f7f3647703b07c2cd27a7d6fc`. O JSON de execução foi regenerado por `tools/gerar-contrato.py`. [Publicação oficial](https://pedrosalvatori.github.io/protocolo-reserva-salas/) · [Commit oficial](https://github.com/pedrosalvatori/protocolo-reserva-salas/commit/8be511bd87f185a8e26f0d1577d002aadde997f3) · [YAML local](asyncapi.yaml).

Na versão 2.10.0, omitir `room_id` em `read_room` resultava em 400. Na versão 2.11.0, a regra 9.16 permite omitir a chave. O servidor retorna `count` como string e `rooms` na ordem usada por `list_rooms`. Uma consulta coletiva a um banco sem salas retorna 200 com `"count":"0"` e `"rooms":[]`. Os filtros e o cálculo de disponibilidade de `list_rooms` continuam operando como na 2.10.0.

| Campos enviados em `read_room` | Resposta 200 |
|---|---|
| `room_id` | Cadastro e slots da sala no nível principal. |
| `room_id` e `date` | Cadastro, slots, data e agenda da sala no nível principal. |
| Nenhum dos dois | Quantidade e cadastros das salas. |
| Apenas `date` | Data e quantidade no nível principal. Cada sala traz sua agenda, vazia se não funcionar na data. |

O servidor usa a mesma montagem de agenda nas duas variantes. Quem está autenticado vê o nome de quem reservou. Admin e titular também veem o ID. A validação mantém a precedência 400 de formato e calendário → 401 de sessão → 404 para ID válido e inexistente. O transporte preserva a diferença entre uma chave ausente e um `null` explícito. Datas passadas válidas podem ser consultadas.

Swing oferece **Todas as salas** na seleção editável. O console oferece a mesma consulta deixando o número em branco. O cliente valida a variante, o total, a data, os dados de cada sala e os horários esperados da grade. Quando uma agenda contém reservas, o cliente consulta `read_user` com o mesmo token para confirmar nome e perfil antes de exibir ou registrar a agenda. Na apresentação de hoje, o Swing oculta horários livres que já começaram. O JSON lido do servidor mantém a agenda integral.

A emissão de respostas e a leitura do cliente usam LF sem limite de 8192 bytes. O limite continua na emissão e na recepção das requisições. A agenda dos seis laboratórios mediu **12.758 bytes incluindo LF**, sem truncamento e com operações subsequentes na mesma conexão. Swing e terminal registraram as respostas grandes. O cliente e o servidor mascaram senha e token no tráfego exibido.

As rotas de transferência de reservas e os locks JDBC da 2.10.0 foram preservados. A regressão exercitou troca de sala e dia, lock de origem/destino em ordem crescente, atomicidade, liberação de faixas, precedências e validações temporais.

## Carga de avaliação

A interpretação adotada é **33 contas comuns além do administrador inicial, totalizando 34 contas em banco limpo**. A carga cria seis laboratórios ativos de capacidade 30, com localização distinta, computadores e projetor. O cruzamento de `x-dias` com `x-horarios` do contrato produz **102 slots por laboratório** e **612 no conjunto**. São seis dias, de segunda a sábado, com seis aulas de manhã, seis à tarde e cinco à noite. A carga começa com zero reservas.

| Contas exclusivamente de demonstração | E-mail | Senha |
|---|---|---|
| Administrador inicial obrigatório | `admin@admin.com` | `admin` |
| `demolabaa`–`demolabaz` e `demolabba`–`demolabbg` | Nome da conta + `@ep3.example.com` | `DemoEP3211` |

`DadosAvaliacao` reutiliza a inicialização padrão do admin e valida as requisições de cadastro com o contrato. O lote de demonstração reutiliza o cadastro de contas e salas numa transação exclusiva JDBC. Se houver erro no lote, o repositório faz rollback. O cadastro usa PBKDF2-HMAC-SHA256 com 120.000 iterações e salt aleatório de 16 bytes para cada conta. Quando já existe nome ou e-mail correspondente, a carga preserva o cadastro encontrado. Salas existentes com o mesmo nome também são preservadas, assim como senhas e reservas. A inicialização normal do servidor executa apenas o bootstrap do admin conforme a regra 3.15.

Use os comandos na raiz do projeto. Prepare a conta JDBC e preencha `config/mysql.properties` conforme o README. A importação do schema abaixo destina-se a bancos novos. Um banco já migrado até a 004 usa as mesmas tabelas com esta versão. [Configuração do banco](../README.md#preparação-do-mysqlmariadb).

**Linux**

```bash
mysql -u CONTA_DE_PREPARACAO -p < sql/schema.sql
./build.sh --classes-only
java -cp 'build/classes:lib/*' br.edu.utfpr.sd.ep1.DadosAvaliacao config/mysql.properties
```

**Windows com XAMPP**

Inicie o MySQL no painel do XAMPP. Para banco novo, importe o schema no Prompt de Comando.

```bat
C:\xampp\mysql\bin\mysql.exe -u CONTA_DE_PREPARACAO -p < sql\schema.sql
```

Compile e execute a carga no PowerShell.

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\build.ps1 -SomenteClasses
java -cp 'build/classes;lib/*' br.edu.utfpr.sd.ep1.DadosAvaliacao config/mysql.properties
```

Em banco limpo, o comando informa 33 contas comuns e 6 laboratórios criados. Uma segunda execução informa zero criados e preserva os dados. Na verificação, os 33 logins funcionaram, os 34 salts eram distintos e a senha alterada de uma das contas continuou válida após repetir a carga e reiniciar o servidor.

## Testes e regressão

Execução em Linux com OpenJDK 17, X11, Node.js 24, MySQL 8.4.11 e MariaDB 10.4.34. Cada motor tinha uma instância isolada em loopback e sua própria configuração para `ep1_reserva_salas_teste`. A interoperabilidade usou um terceiro schema descartável. O banco da avaliação ficou fora das baterias.

| Bateria | Resultado final por motor, quando aplicável |
|---|---|
| Arquivo e EP-1 | 11 e 218 verificações aprovadas, respectivamente. 64 respostas registradas na EP-1. |
| Comunicação TCP | 46 casos e 576 verificações aprovadas, incluindo LF, CRLF, UTF-8, erros de tamanho, fragmentação e reconexão. |
| EP-2 com JDBC | 197 verificações e 80 respostas TCP. |
| EP-3 funcional com JDBC | 193 verificações, incluindo transferência, precedência, rollback e persistência. |
| Protocolo 2.11.0 e carga | 172 verificações. |
| Swing e aplicação integrada | 45 verificações na GUI EP-1, aplicação integrada aprovada, 22 verificações na GUI EP-2 e 88 na GUI EP-3. |
| Testador oficial original da 2.11.0 | **107 aprovados, 0 reprovados e 0 pulados** em cada motor. |

O resultado final das baterias foi de **zero reprovações e zero casos bloqueados**. Durante a implementação, o teste de `null` explícito revelou que a serialização o omitia. O ajuste fez `room_id: null` e `date: null` chegarem ao servidor como enviados e receberem 400.

| Casos do roteiro obrigatório | Evidência de execução |
|---|---|
| 1–8 e 20 | Quatro variantes, banco vazio, seis laboratórios, 17 aulas por sala em uma segunda-feira, ID inexistente e domingo sem funcionamento. |
| 9–16 | ID e data vazios, nulos ou inválidos, data inexistente, data passada válida, token inválido e expirado e prioridade dos erros. |
| 17–19 | Admin e dono recebem o ID. Outro usuário recebe o nome sem o ID. |
| 21–23 | Agenda de 12.758 bytes, validação contextual e estrutural, logs e renderização em Swing e console. |
| 24–28 | Carga inicial, repetição sem duplicidades, login das 33 contas, conferência dos 612 slots, persistência e ausência de recriação automática após exclusão. Também foi verificado rollback do lote. |

A concorrência executou **50 rodadas em cada um de 14 cenários por motor**, com duas JVMs compartilhando o banco na mesma instância de teste e uma prova adicional de independência entre salas. Foram **2.800 pedidos e 2.800 respostas** no total, com zero pares duplicados, erros inesperados, timeouts ou deadlocks.

| Motor | Pedidos e respostas | Sucessos | Conflitos e 404 esperados |
|---|---:|---:|---:|
| MySQL 8.4.11 | 1.400 / 1.400 | 1.000 | 400 |
| MariaDB 10.4.34 | 1.400 / 1.400 | 996 | 404 |

O testador oficial em Node.js acessou o servidor Java via TCP. Um cliente independente em Python enviou requisições fragmentadas e agrupou duas linhas no mesmo socket. Ele recebeu o JSON de 12.758 bytes completo e leu a resposta seguinte na mesma conexão. No sentido inverso, um servidor Python enviou uma resposta dividida perto do limite de 8192 bytes. O console Java a interpretou até o último horário e concluiu o logout. Em um segundo cenário, o servidor Python enviou um ID de reserva de terceiro. O console rejeitou a agenda antes de exibir ou registrar o ID.

Para repetir a regressão e o testador oficial, use um banco de testes preparado e execute `./testar.sh --oficial config/mysql-test.properties`. O script baixa o testador do commit fixado, verifica o YAML e executa o Java e o Node.js. Em Windows, `testar.ps1` roda a bateria Java, e `python tools/testar-protocolo.py config/mysql-test.properties` roda o testador oficial após a compilação. [Preparação dos testes](../README.md#testes).

A execução foi feita em Linux com os dois motores JDBC. Os comandos PowerShell/XAMPP estão documentados e aguardam execução na máquina Windows.

## Arquivos alterados

| Área | Arquivos |
|---|---|
| Contrato | `.gitattributes`, `docs/asyncapi.yaml`, `Contrato.java`, `tools/gerar-contrato.py` e `contrato-2.11.0.json` em substituição ao recurso 2.10.0. |
| Servidor e carga | `SalaService.java`, `UsuarioService.java`, `DadosAvaliacao.java` e `Protocolo.java`. |
| Cliente | `Cliente.java`, `ClienteGui.java`, `ClienteTcp.java`, `OperacoesCliente.java`, `PainelOperacoes.java` e `ValidacaoResposta.java`. |
| Testes | `TesteProtocolo211.java`, `TesteGuiEp3.java`, `testar.sh`, `testar.ps1`, `build.xml` e `tools/testar-protocolo.py`. |
| Documentação | `README.md`, `docs/EP3-ROTEIRO-AVALIACAO.md`, `docs/INTEROPERABILIDADE.md` e este relatório. |

## Roteiro para a avaliação

1. Inicie o MySQL/MariaDB, confira `config/mysql.properties` e execute `DadosAvaliacao` com os comandos acima.
2. No Linux, abra `./servidor.sh --gui 5000 config/mysql.properties`. No Windows, execute `powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\servidor.ps1 --gui 26000 config/mysql.properties`. Clique em **Iniciar**.
3. Abra dois clientes. No Linux, execute `./cliente.sh 127.0.0.1 5000` em cada terminal. No Windows, execute `powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\cliente.ps1 127.0.0.1 26000`. Entre como `demolabaa` e `demolabab` com os e-mails e a senha da tabela.
4. Em **Salas e agenda → Consultar salas e agendas**, teste **Todas as salas** e o número de um laboratório, com a data em branco e com a próxima segunda-feira futura. Confira os seis resultados, os horários e o JSON na aba de mensagens. Consulte um domingo para ver as agendas vazias.
5. Como `demolabaa`, reserve **07:30–08:20** nessa segunda-feira em **Laboratorio 01**. Consulte a agenda coletiva nos dois clientes e, por fim, como administrador. Todos veem o nome. Apenas titular e admin veem o ID. Cancele a reserva e encerre as sessões.
