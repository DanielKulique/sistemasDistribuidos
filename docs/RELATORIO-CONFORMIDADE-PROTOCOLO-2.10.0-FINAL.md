# Relatório final de conformidade com o protocolo 2.10.0

A revisão passou nos **105 casos do testador oficial 2.10.0** e nos **51 requisitos da matriz**. O servidor preserva o ID ao trocar sala e data e confirma a liberação da faixa original na mesma transação. Swing e console montam a troca e apresentam o novo 404 como resposta normal. Foram observadas zero reservas duplicadas, zero perdas de atualização nos cenários verificados e zero deadlocks em **2.800 pedidos concorrentes** distribuídos entre MySQL e MariaDB.

A referência é o AsyncAPI publicado em **25/11/2026**, commit `e68752a97a1cf90060f3c13e275e8123f5f9a66b`. O YAML local é idêntico ao publicado e ao arquivo desse commit, com SHA-256 `5de82920dbc37da614698997ebfcf680de92212cb3987e0062b330826ee0960e`. O gerador existente produziu o JSON que o Java carrega no classpath. A [auditoria de 26/11/2026](RELATORIO-CONFORMIDADE-PROTOCOLO.md) foi preservada byte a byte como linha de base. [YAML oficial](https://pedrosalvatori.github.io/protocolo-reserva-salas/asyncapi.yaml) · [Commit](https://github.com/pedrosalvatori/protocolo-reserva-salas/commit/e68752a97a1cf90060f3c13e275e8123f5f9a66b)

## Antes e depois

| Indicador | Antes | Depois |
|---|---|---|
| Versão local | 2.9.2 | **2.10.0** |
| Conformidade efetivamente verificada | 79,17% (38/48, com 51 linhas de matriz) | **100% (51/51 na mesma matriz)** |
| Testador oficial 2.10.0 | 102/105 | **105/105**, sem casos pulados |
| Baterias Java comparáveis | 13/13 | **13/13**, com novas verificações |
| Casos individuais reprovados, nos mesmos 312 casos | 23 | **0 vigentes, 1 divergência esperada do testador histórico** |
| Reservas duplicadas | 0 | **0**, com 700 disputas de duas requisições por motor e uma prova adicional de independência |
| Lock por sala conforme protocolo | Não | **Sim**, com duas salas em ordem numérica na transferência |
| Troca de sala e dia | Não conforme | **Conforme**, com o mesmo ID e liberação atômica |

O denominador sobe de 48 para 51 porque R15, D08 e D10, antes apenas analisados, ganharam evidência de execução. A métrica atribui um ponto por linha da matriz e reflete os cenários exercitados. A coluna de casos comparáveis inclui a execução inalterada do testador 2.9.2. Seu caso de `date` proibido espera o 400 da regra antiga e recebe o 200 da regra vigente. As demais 101 asserções antigas passaram. Os 210 casos comparáveis aplicáveis à 2.10.0 passaram.

## Causas e correções

| Achado da auditoria | Correção verificada |
|---|---|
| D01/D02 · YAML e JSON 2.9.2 proibiam sala/data. O serviço só avaliava a sala original. | Novo schema e serviço aceitam omissão e vazio nas duas chaves opcionais. Os quatro campos legados continuam requeridos e aceitam vazio. Com formato e sessão válidos, verifica reserva, sala de destino, dono, encerramento, capacidade, período e conflitos na ordem da seção 4. Destino inexistente responde `404 Sala nao encontrada`. |
| D03 · O relógio só era consultado para um início novo. | A validação usa o período combinado e São Paulo. Fim passado ou igual ao instante atual é rejeitado. Uma reserva em andamento pode manter o início ao encurtar para um fim futuro ou editar metadados. Mudar o início, transferir a faixa ou estendê-la exige início resultante que ainda não seja passado. Para liberar a faixa inteira, usa-se `delete_reservation`. |
| D04/D09 · O formulário não tinha sala/dia e o cliente rejeitava o novo 404. | Swing e console geram a atualização a partir do contrato 2.10.0. Swing usa seleção editável quando há salas no catálogo, carregado por listagem ou consulta, e aceita digitação do ID. O console oferece os IDs e os nomes antes de montar a troca. O 404 segue pela conexão sem reenvio e aparece na interface. |
| D05/D06 · A GUI mostrava o passado como vaga atual e aceitava agenda fora de contexto. | A agenda bruta continua representando o dia completo, inclusive aulas passadas. A GUI oculta aulas já iniciadas na apresentação das vagas de hoje e deixa de apresentar a faixa já iniciada como opção de reserva. O cliente confere ID, data, contexto, ordem, completude, código UTFPR e limites das aulas da agenda. Também correlaciona sala, data e período de disponibilidade com o pedido. |
| D07/D08 · Um único lock serializava todas as operações. Não existia transferência. | As linhas das salas são bloqueadas no InnoDB. Uma transferência mantém os locks até confirmar a nova sala/data ou reverter a operação inteira. A decisão usa um snapshot iniciado após os locks. |
| D10/D11 · Após erros a GUI só mostrava a mensagem. O teste cruzado falhava na ida ao servidor local. | O cliente apresenta o erro e recarrega a listagem relacionada no 404. Em conflitos de sala ou faixa, preserva o formulário e oferece a consulta de alternativas. Quando data e faixa foram preenchidas, consulta a disponibilidade nesse intervalo. As quatro combinações TCP passaram e a troca nativa foi exercitada em Swing e console. |

A redação da seção 4 e da regra 9.3 sobre início resultante passado admite a exceção explícita para encurtar uma reserva em andamento. A implementação mantém o início nessa redução e em alterações de metadados, com fim ainda futuro. A disponibilidade usa reservas ativas para conflito conforme §5.4 e aceita consultas históricas. A agenda registra as ocupações históricas conforme §8.5. Esses comportamentos foram testados com relógio controlado. [Contrato e regras](https://github.com/pedrosalvatori/protocolo-reserva-salas/blob/e68752a97a1cf90060f3c13e275e8123f5f9a66b/asyncapi.yaml#L114)

## Concorrência e persistência

1. A linha de `controle_contas` é compartilhada pelas operações de salas e reservas. Cadastro, login, logout, exclusão, mudanças de conta/perfil e operações internas de manutenção usam a trava exclusiva, preservando sessão única, unicidade dos usuários e a proteção do último admin. O lock de sessão protege a renovação e a expiração do token individual.
2. Criação, cancelamento e alteração de reserva, alteração e exclusão de sala bloqueiam as linhas relevantes em `salas` com `FOR UPDATE`. O ID decimal é comparado numericamente. Na transferência, a origem é consultada inicialmente para planejar a ordem e reconferida no snapshot de `REPEATABLE READ`, depois de obter os locks. Se a origem mudou durante a espera, a transação recomeça com os IDs atuais. Sem mudança de sala, o lock de sala é único.
3. O estado completo é lido em um snapshot consistente e somente diferenças são gravadas. As mudanças de sala, data e intervalo usam a mesma linha da reserva. Em caso de falha JDBC, o rollback conserva a origem e desfaz a renovação de sessão daquela transação. A sequência global de IDs é acessada no fechamento de uma criação bem-sucedida. Atualizações em salas distintas podem prosseguir enquanto outra sala aguarda um lock. O índice único de nome mantém a unicidade de salas.
4. As garantias são do InnoDB e valem para JVMs distintas que compartilham a base. Uma prova JDBC manteve a sala A bloqueada e deixou uma reserva na sala B confirmar na outra JVM, com a mesma sessão. Baterias de concorrência verificaram o estado gravado por JDBC após as disputas, incluindo o ID e a integração de alterações concorrentes da mesma reserva. A migração 004 foi aplicada duas vezes em cada motor sobre schema anterior com dados de exemplo. A linha de controle foi criada e os dados e contadores anteriores permaneceram iguais.

[Locks e snapshot](../src/main/java/br/edu/utfpr/sd/ep1/RepositorioMySql.java#L44) · [Transação](../src/main/java/br/edu/utfpr/sd/ep1/RepositorioMySql.java#L101) · [Migração](../sql/migrations/004-protocolo-2.10.0.sql)

## Matriz de 51 requisitos

Os identificadores correspondem à auditoria anterior. Cada linha tem evidência de execução relevante. O testador oficial, os testes Java e os testes independentes foram usados juntos para avaliar formatos, respostas, precedências e regras de negócio.

| Requisito | Resultado | Evidência da implementação e dos testes |
|---|---|---|
| OP01 · `register` | CONFORME E TESTADO | Oficial e EP-1 confirmaram cadastro, unicidade, credenciais sem token e novo perfil comum. [UsuarioService.java:101](../src/main/java/br/edu/utfpr/sd/ep1/UsuarioService.java#L101) |
| OP02 · `login` | CONFORME E TESTADO | Oficial e EP-1 confirmaram formato, precedência, token de 64 hex e apenas uma sessão concorrente. [UsuarioService.java:118](../src/main/java/br/edu/utfpr/sd/ep1/UsuarioService.java#L118) |
| OP03 · `logout` | CONFORME E TESTADO | Oficial, TCP e Swing confirmaram invalidação, espera pela resposta e logout após reconexão. [ClienteTcp.java:55](../src/main/java/br/edu/utfpr/sd/ep1/ClienteTcp.java#L55) |
| OP04 · `read_user` | CONFORME E TESTADO | Oficial e EP-1 confirmaram identidade pelo token, resposta sem senha e cadastro completo. [UsuarioService.java:170](../src/main/java/br/edu/utfpr/sd/ep1/UsuarioService.java#L170) |
| OP05 · `update_user` | CONFORME E TESTADO | Oficial e EP-1 exercitaram e-mail proibido, conflito, campos vazios e atualização mantendo sessão. [UsuarioService.java:184](../src/main/java/br/edu/utfpr/sd/ep1/UsuarioService.java#L184) |
| OP06 · `delete_user` | CONFORME E TESTADO | Oficial e regressão confirmaram formato, erro de senha com sessão preservada, proteção do admin e exclusão de dependentes. [UsuarioService.java:195](../src/main/java/br/edu/utfpr/sd/ep1/UsuarioService.java#L195) |
| OP07 · `admin_list_users` | CONFORME E TESTADO | Oficial, EP-2 e cruzamentos validaram permissão pela sessão e lista com contagem, sem senha. [UsuarioService.java:225](../src/main/java/br/edu/utfpr/sd/ep1/UsuarioService.java#L225) |
| OP08 · `admin_read_user` | CONFORME E TESTADO | Oficial e EP-2 confirmaram leitura autorizada, 404 e GUI administrativa. [UsuarioService.java:235](../src/main/java/br/edu/utfpr/sd/ep1/UsuarioService.java#L235) |
| OP09 · `admin_update_user` | CONFORME E TESTADO | Oficial e EP-2 confirmaram senha, perfil, unicidade, último admin e efeito imediato na whitelist. [UsuarioService.java:240](../src/main/java/br/edu/utfpr/sd/ep1/UsuarioService.java#L240) |
| OP10 · `admin_delete_user` | CONFORME E TESTADO | Oficial e EP-2 confirmaram remoção da conta, reserva e sessão e proteção do último admin. [UsuarioService.java:243](../src/main/java/br/edu/utfpr/sd/ep1/UsuarioService.java#L243) |
| OP11 · `create_room` | CONFORME E TESTADO | Oficial, EP-2 e Swing confirmaram criação ativa, grade, recursos, autorização e nome único. [SalaService.java:97](../src/main/java/br/edu/utfpr/sd/ep1/SalaService.java#L97) |
| OP12 · `list_rooms` | CONFORME E TESTADO | Oficial e TCP confirmaram filtros opcionais, trio completo, `available` contextual, contagem e lista extensa. [SalaService.java:109](../src/main/java/br/edu/utfpr/sd/ep1/SalaService.java#L109) |
| OP13 · `read_room` | CONFORME E TESTADO | Oficial, cruzamento e I21/I28–I30 validaram agenda por data, acesso aos dados da reserva e ausência de agenda sem data. [SalaService.java:128](../src/main/java/br/edu/utfpr/sd/ep1/SalaService.java#L128) |
| OP14 · `update_room` | CONFORME E TESTADO | Oficial, EP-2 e concorrência confirmaram precedência de nome e capacidade, recursos, slots e estado administrativo. [SalaService.java:145](../src/main/java/br/edu/utfpr/sd/ep1/SalaService.java#L145) |
| OP15 · `delete_room` | CONFORME E TESTADO | Oficial, EP-3 e concorrência verificaram remoção autorizada, proteção de reservas ativas e consistência com criação concorrente. [SalaService.java:138](../src/main/java/br/edu/utfpr/sd/ep1/SalaService.java#L138) |
| OP16 · `check_availability` | CONFORME E TESTADO | Oficial, I26 e cruzamento confirmaram disponibilidade informativa, precedência e período. EP-3 confirmou consulta histórica. [SalaService.java:122](../src/main/java/br/edu/utfpr/sd/ep1/SalaService.java#L122) |
| OP17 · `create_reservation` | CONFORME E TESTADO | Oficial, I19–I22, EP-3 e concorrência confirmaram formato, capacidade, disponibilidade, nascimentos concorrentes e persistência. [ReservaService.java:30](../src/main/java/br/edu/utfpr/sd/ep1/ReservaService.java#L30) |
| OP18 · `list_reservations` | CONFORME E TESTADO | Oficial, EP-3 e cruzamentos confirmaram filtros, escopo mine/all, autorização e lista vazia para sala inexistente. [ReservaService.java:17](../src/main/java/br/edu/utfpr/sd/ep1/ReservaService.java#L17) |
| OP19 · `read_reservation` | CONFORME E TESTADO | Oficial, EP-3 e cruzamentos validaram ID, dados, dono/admin e precedência de 404. [ReservaService.java:44](../src/main/java/br/edu/utfpr/sd/ep1/ReservaService.java#L44) |
| OP20 · `update_reservation` | CONFORME E TESTADO | Oficial, I01–I18, I23–I27, Swing e console confirmaram todos os campos, transferência, permanência do ID e falhas de destino. [ReservaService.java:62](../src/main/java/br/edu/utfpr/sd/ep1/ReservaService.java#L62) |
| OP21 · `delete_reservation` | CONFORME E TESTADO | Oficial, I31/I32 e concorrência confirmaram cancelamento e liberação, reexclusão em 404 e encerrada em 409. [ReservaService.java:50](../src/main/java/br/edu/utfpr/sd/ep1/ReservaService.java#L50) |
| R01 · Admin inicial | CONFORME E TESTADO | Oficial e EP-3 exercitaram criação antes de aceitar conexão e conflito legado preservado. [UsuarioService.java:38](../src/main/java/br/edu/utfpr/sd/ep1/UsuarioService.java#L38) |
| R02 · Whitelist | CONFORME E TESTADO | Oficial e EP-2 testaram promoção, rebaixamento, ausência de poder por campo externo e invalidação da sessão. [UsuarioService.java:208](../src/main/java/br/edu/utfpr/sd/ep1/UsuarioService.java#L208) |
| R03 · Sessões | CONFORME E TESTADO | EP-1, EP-3 JDBC e Swing confirmaram expiração, renovação após 403/404/409, persistência e alteração de senha/perfil. [UsuarioService.java:134](../src/main/java/br/edu/utfpr/sd/ep1/UsuarioService.java#L134) |
| R04 · Slots e grade UTFPR | CONFORME E TESTADO | Oficial e EP-2 cobriram formato de dia/aula, regras de intervalo, slots duplicados e fora da grade. [SalaService.java:50](../src/main/java/br/edu/utfpr/sd/ep1/SalaService.java#L50) |
| R05 · Capacidade e precedência | CONFORME E TESTADO | EP-2, EP-3 e I13–I16 confirmaram capacidade e ordem de inativa, funcionamento e conflito na operação. [ReservaService.java:65](../src/main/java/br/edu/utfpr/sd/ep1/ReservaService.java#L65) |
| R06 · Autoconflito, dia e simultaneidade | CONFORME E TESTADO | Oficial, I18–I20 e disputas confirmaram exclusão da reserva alterada, adjacência e mesmo usuário em salas distintas. [SalaService.java:63](../src/main/java/br/edu/utfpr/sd/ep1/SalaService.java#L63) |
| R07 · Agenda bruta de hoje | CONFORME E TESTADO | I21 e teste Swing garantiram que o wire mantém aulas passadas e a apresentação de hoje usa filtro próprio. [SalaService.java:165](../src/main/java/br/edu/utfpr/sd/ep1/SalaService.java#L165) |
| R08 · Liberação parcial | CONFORME E TESTADO | EP-3 e I24–I26 confirmaram redução em andamento com fim futuro e disponibilidade imediata da faixa retirada. [ReservaService.java:64](../src/main/java/br/edu/utfpr/sd/ep1/ReservaService.java#L64) |
| R09 · TCP, porta e paralelismo | CONFORME E TESTADO | TCP real, Swing e concorrência verificaram sockets, porta editável, IP do cliente e vários atendimentos simultâneos. [ServidorTcp.java:57](../src/main/java/br/edu/utfpr/sd/ep1/ServidorTcp.java#L57) |
| R10 · UTF-8, JSON, LF e limites | CONFORME E TESTADO | TCP e oficial confirmaram UTF-8 estrito, LF, limite do pedido, recuperação de linha, tolerância de CRLF e resposta extensa. [Protocolo.java:44](../src/main/java/br/edu/utfpr/sd/ep1/Protocolo.java#L44) |
| R11 · Envelopes e erros de wire | CONFORME E TESTADO | TCP e oficial exercitaram 400 de framing e operação, processamento da próxima linha, requisições fragmentadas e múltiplas linhas. [ServidorTcp.java:71](../src/main/java/br/edu/utfpr/sd/ep1/ServidorTcp.java#L71) |
| R12 · Inatividade e reconexão | CONFORME E TESTADO | T01 mediu 300,100 s e confirmou token em nova conexão. TCP exerceu reenvio e logout com perda de resposta. [ClienteTcp.java:55](../src/main/java/br/edu/utfpr/sd/ep1/ClienteTcp.java#L55) |
| R13 · Tipos, formatos e ordem | CONFORME E TESTADO | Oficial, TCP, I05–I16 e I35 confirmaram erros antes da autorização, campos adicionais ignorados e mensagens exatas. [UsuarioService.java:72](../src/main/java/br/edu/utfpr/sd/ep1/UsuarioService.java#L72) |
| R14 · Erros inesperados e rollback | CONFORME E TESTADO | EP-3 injetou falha JDBC em atualização e em transferência e conferiu resposta, recuperação e estado original. [RepositorioMySql.java:169](../src/main/java/br/edu/utfpr/sd/ep1/RepositorioMySql.java#L169) |
| R15 · Variante 500 nas 21 operações | CONFORME E TESTADO | A suíte de comunicação injetou falha em cada operação pela rede e o cliente aceitou os 21 envelopes 500 exatos. [TesteComunicacao.java:796](../src/test/java/br/edu/utfpr/sd/ep1/TesteComunicacao.java#L796) |
| R16 · Persistência relacional | CONFORME E TESTADO | EP-2, EP-3, concorrência e migração passaram nos dois motores. Houve releitura após reinício e verificação dos FKs pelo estado gravado. [RepositorioMySql.java:237](../src/main/java/br/edu/utfpr/sd/ep1/RepositorioMySql.java#L237) |
| R17 · GUI cliente | CONFORME E TESTADO | Swing de EP-1/2/3, G01/G02 e conexão real confirmaram formulários, estado de sessão, tráfego e interface responsiva. [ClienteGui.java:226](../src/main/java/br/edu/utfpr/sd/ep1/ClienteGui.java#L226) |
| R18 · GUI servidor | CONFORME E TESTADO | Suíte Swing confirmou porta, início/parada e correspondência entre os registros na GUI e no terminal. [TesteGuiEp3.java:211](../src/test/java/br/edu/utfpr/sd/ep1/TesteGuiEp3.java#L211) |
| R19 · Usuários logados | CONFORME E TESTADO | Swing confirmou login, logout, expiração, remoção, mudança de perfil e atualização após outra instância. [ServidorGui.java:175](../src/main/java/br/edu/utfpr/sd/ep1/ServidorGui.java#L175) |
| D01 · Sala/data aceitas | CONFORME E TESTADO | Oficial e I01–I08 confirmaram troca simples/conjunta, vazio, omissão, nulo e tipo inválido. [ReservaService.java:90](../src/main/java/br/edu/utfpr/sd/ep1/ReservaService.java#L90) |
| D02 · Destino e prioridade | CONFORME E TESTADO | Oficial, EP-3 e I09–I16/I33 confirmaram reserva antes da sala, 401, 403, capacidade, estado, grade e conflito no destino. [ReservaService.java:39](../src/main/java/br/edu/utfpr/sd/ep1/ReservaService.java#L39) |
| D03 · Fim resultante passado | CONFORME E TESTADO | I23 e EP-3 confirmaram 400 para passado e no instante atual, preservação do registro e redução com fim futuro. [ReservaService.java:66](../src/main/java/br/edu/utfpr/sd/ep1/ReservaService.java#L66) |
| D04 · Troca em Swing e console | CONFORME E TESTADO | TesteGuiEp3 e CLI1–CLI3 comprovaram novos campos e mudanças efetivas com o mesmo ID. [PainelOperacoes.java:102](../src/main/java/br/edu/utfpr/sd/ep1/PainelOperacoes.java#L102) |
| D05 · Aulas de hoje na GUI | CONFORME E TESTADO | G01 e teste Swing com `Clock` verificaram que a tabela mostra a próxima aula mantendo o JSON original. [PainelOperacoes.java:212](../src/main/java/br/edu/utfpr/sd/ep1/PainelOperacoes.java#L212) |
| D06 · Contexto da agenda | CONFORME E TESTADO | C09–C12 e TCP simulado testaram data, sala, presença da agenda e hora incompatível com a grade. [ValidacaoResposta.java:69](../src/main/java/br/edu/utfpr/sd/ep1/ValidacaoResposta.java#L69) |
| D07 · Lock por sala | CONFORME E TESTADO | Concorrência verificou exclusão mútua da mesma sala e outra sala livre sob lock JDBC retido, inclusive com a mesma sessão. [RepositorioMySql.java:62](../src/main/java/br/edu/utfpr/sd/ep1/RepositorioMySql.java#L62) |
| D08 · Transferência atômica | CONFORME E TESTADO | 50 trocas opostas e 50 disputas de criação/transferência por motor, rollback JDBC e comparação do estado gravado. [TesteConcorrenciaEp3.java:116](../src/test/java/br/edu/utfpr/sd/ep1/TesteConcorrenciaEp3.java#L116) |
| D09 · Novo 404 no cliente | CONFORME E TESTADO | C02, TCP, GUI e CLI4 aceitaram `Sala nao encontrada` como erro de negócio e mantiveram a sessão. [TesteComunicacao.java:495](../src/test/java/br/edu/utfpr/sd/ep1/TesteComunicacao.java#L495) |
| D10 · Erros e continuidade da GUI | CONFORME E TESTADO | TesteGuiEp3 recebeu 404 com recarga e 409 com alternativa disponível na tabela de salas. [TesteGuiEp3.java:106](../src/test/java/br/edu/utfpr/sd/ep1/TesteGuiEp3.java#L106) |
| D11 · Interoperabilidade mista | CONFORME E TESTADO | C e D passaram 50/50 ao todo. A e B passaram mais 50/50, com trocas em todos os sentidos. [ValidacaoResposta.java:12](../src/main/java/br/edu/utfpr/sd/ep1/ValidacaoResposta.java#L12) |

## Execução e evidências

A aplicação foi compilada para Java 17 e executada com OpenJDK 17.0.21.1 em Linux. As interfaces Swing foram exercitadas em X11. Os testes usaram MySQL 8.4.11 e MariaDB 10.4.34, cada um com uma instância descartável acessada via loopback, configurações temporárias e banco `ep1_reserva_salas_teste`. Os testes de migração e inatividade usaram schemas próprios no laboratório. O Node.js 24.20.0 executou o testador original do commit fixado. O projeto independente do Pedro foi compilado e executado em Java 21 com armazenamento TXT em diretório temporário.

| Bateria Java | Execuções aprovadas | Evidência |
|---|---:|---|
| Arquivo legado e EP-1 | 2 | 11 e 218 verificações, respectivamente |
| Comunicação | 1 | 46 casos, 576 verificações, inclusive envelope 500 para cada uma das 21 operações |
| EP-2 em MySQL e MariaDB | 2 | 197 verificações e 80 respostas TCP por motor |
| EP-3 funcional em MySQL e MariaDB | 2 | 193 verificações por motor, incluindo precedência no destino, tempo controlado e preservação da origem após falha SQL |
| Concorrência EP-3 em MySQL e MariaDB | 2 | 50 rodadas em cada um dos 14 cenários por motor, além da prova de independência |
| Swing EP-1, aplicação integrada, Swing EP-2, Swing EP-3 | 4 | 45, teste de aplicação integrada, 22 e 77 verificações, respectivamente. Swing EP-3 cobriu 404, 409 e a troca real |
| **Total** | **13/13** | **0 reprovadas e 0 bloqueadas** |

| Casos individuais comparáveis aos da auditoria | Executados | Aprovados | Reprovados | Bloqueados |
|---|---:|---:|---:|---:|
| Oficial 2.10.0 | 105 | 105 | 0 | 0 |
| Oficial 2.9.2, cenário histórico | 102 | 101 | 1 esperado | 0 |
| TCP independente para o servidor, I01–I35 | 35 | 35 | 0 | 0 |
| Servidor TCP simulado independente para o cliente, C01–C17 | 17 | 17 | 0 | 0 |
| Projeto do Pedro → servidor local | 25 | 25 | 0 | 0 |
| Cliente local → servidor do Pedro | 25 | 25 | 0 | 0 |
| Swing suplementar, G01–G02 | 2 | 2 | 0 | 0 |
| Timeout padrão, T01 | 1 | 1 | 0 | 0 |
| **Total comparável** | **312** | **311** | **1 histórico** | **0** |

T01 observou EOF após **300,100 s**. Consulta e logout com o mesmo token em outra conexão receberam 200. Além dos 312 casos comparáveis, passaram **56 casos suplementares** com as duas combinações do mesmo projeto (50), a execução do console (4) e a migração nos dois motores (2). As verificações internas das baterias Java estão contabilizadas somente na primeira tabela.

| Motor | Rodadas concorrentes | Pedidos/respostas | Sucessos / erros de negócio esperados | Duplicidades, erros inesperados, timeouts e deadlocks |
|---|---:|---:|---:|---|
| MySQL 8.4.11 | 700 | 1.400/1.400 | 993 / 407 | 0 em cada métrica |
| MariaDB 10.4.34 | 700 | 1.400/1.400 | 997 / 403 | 0 em cada métrica |

Os cenários concorrentes incluíram mesma faixa, sobreposição parcial, horários adjacentes, ampliação concorrente com criação e criação idêntica em outra JVM. Também incluíram criação em salas distintas pela mesma sessão, trocas opostas, criação concorrente com transferência, atualização do mesmo ID em ambas as JVMs, liberação parcial, cancelamento duplo, duas ampliações conflitantes, inativação de sala e exclusão concorrente de sala. Depois de cada disputa, a suíte conferiu quantidade e sobreposição em JDBC, além dos campos e das alterações acumuladas quando aplicável. Os 409 e 404 previstos foram assertados conforme o cenário. As contagens dependem de qual pedido vence a disputa.

### Interoperabilidade

| Cliente → servidor | Casos aprovados | Troca de sala e dia |
|---|---:|---|
| Local → local | 25/25 | 200, mesmo ID e releitura do destino |
| Pedro → Pedro | 25/25 | 200, mesmo ID e releitura do destino |
| Pedro → local | 25/25 | 200, mesmo ID e releitura do destino |
| Local → Pedro | 25/25 | 200, mesmo ID e releitura do destino |

As pontes usaram o transporte real de cada cliente. As 25 verificações por sentido incluíram autorização, sessão, CRUD, liberação, troca e conferência do estado. Os formulários do projeto local foram exercitados à parte. Swing enviou a transferência conjunta e recebeu o 404 novo. O console realizou troca só de sala, só de dia, conjunta e o erro de destino inexistente. Em todos os casos de sucesso, o ID permanecia o mesmo. A suíte C provocou respostas incompatíveis com sala, data e contexto e confirmou a rejeição. O projeto do Pedro foi usado somente para o cruzamento.

### Reprodução

Com o schema de teste atualizado em cada motor, execute a bateria e o testador oficial usando o arquivo de configuração exclusivo de testes.

```bash
./testar.sh --oficial config/mysql-test.properties
```

O testador local obtém o commit fixado, compara os bytes do YAML com a cópia local, cria uma segunda sala de fixture para o caso de transferência e invoca o testador oficial original. Para repetir somente EP-3 com JDBC use o alvo `test-ep3-db` de `build.xml`. Para repetir os casos de comunicação também é possível usar `./testar.sh --sem-banco --sem-gui`. O relatório histórico descreve a linha de base e as diferenças em cobertura.

## Arquivos alterados

| Área | Arquivos |
|---|---|
| Contrato e ferramentas | `docs/asyncapi.yaml`, `tools/gerar-contrato.py`, `tools/testar-protocolo.py`, `Contrato.java`, `src/main/resources/contrato-2.10.0.json` em substituição ao recurso 2.9.2 |
| Regras e JDBC | `UsuarioService.java`, `ReservaService.java`, `SalaService.java`, `RepositorioUsuarios.java`, `RepositorioMySql.java`, `VerificacaoBancoMySql.java`, `sql/schema.sql` e `sql/migrations/004-protocolo-2.10.0.sql` |
| Cliente | `Cliente.java`, `ClienteGui.java`, `OperacoesCliente.java`, `PainelOperacoes.java`, `ValidacaoResposta.java` |
| Testes Java | `SuporteEp3.java`, `TesteComunicacao.java`, `TesteEp3.java`, `TesteConcorrenciaEp3.java`, `TesteGuiEp3.java` |
| Documentação | `README.md`, `docs/EP3-RELATORIO.md`, `docs/EP3-ROTEIRO-AVALIACAO.md`, `docs/EP3-TESTES.md`, `docs/INTEROPERABILIDADE.md` e este relatório |

## Implantação e pendências

Os cenários do protocolo planejados nesta revisão foram concluídos. A verificação gráfica ocorreu em Linux. Windows e XAMPP ficaram fora da execução. As alterações locais preexistentes de logs foram preservadas, assim como os dados reais e a configuração local. A migração foi aplicada somente nas bases descartáveis.

Para reaproveitar a base da aplicação, pare as instâncias antigas e aplique a [migração 004](../sql/migrations/004-protocolo-2.10.0.sql) uma vez com a conta de preparação. A [migração 003](../sql/migrations/003-ep3.sql) continua indicada para bancos que ainda não receberam o índice de sessões. Bases novas usam o [schema atualizado](../sql/schema.sql).
