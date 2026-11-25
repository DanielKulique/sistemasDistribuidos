# EP-3 · Relatório técnico

A entrega reúne as interfaces Swing do cliente e do servidor, o CRUD de reservas, a consulta de agenda por dia e o acompanhamento das sessões registradas no MySQL/MariaDB.

## Protocolo

O AsyncAPI **2.9.2** publicado corresponde ao commit `b769bf9f21960684ff059eb22554fc7cee222ac5`. O SHA-256 do YAML é `47b39a9300cc9b4b0b16f2b6560635fe03f5e81fc45c9efd49647022fc2b0b20`. O YAML local é idêntico ao publicado e o recurso JSON do Java deriva dele. [Contrato oficial](https://pedrosalvatori.github.io/protocolo-reserva-salas/asyncapi.yaml), [revisão fixada](https://raw.githubusercontent.com/pedrosalvatori/protocolo-reserva-salas/b769bf9f21960684ff059eb22554fc7cee222ac5/asyncapi.yaml), [cópia local](asyncapi.yaml).

As interfaces Swing e de console seguem as principais mudanças publicadas desde a 2.8.0.

- O limite de 8192 bytes inclui LF e vale para requisições. Respostas podem ser maiores. Uma conexão pode receber novas linhas após erros de protocolo ou negócio.
- A validação de formato antecede token, perfil, existência, titularidade, encerramento e conflitos. Filtros enviados precisam ser válidos. A validação de datas considera o calendário e a criação verifica data e hora juntas em `America/Sao_Paulo`.
- `update_room` usa a mensagem oficial de capacidade e exige um campo preenchido. Em recursos, omitir ou enviar `[]` mantém a lista. Enviar `["0"]` remove os recursos. O limite de 100 caracteres para e-mail e a expressão regular dos recursos vêm da versão fixada.
- Sala e data são imutáveis em `update_reservation`. Para trocar uma delas, o contrato usa cancelamento e nova criação. Cancelar exclui a reserva ativa e libera a faixa. Encurtar o intervalo libera parte dela. A API tem uma operação de cancelamento.
- As sessões sobrevivem a renomeação, mudança de senha ou perfil, encerramento do socket e reinício do servidor. Ações com token ativo, inclusive erros de negócio como 403 e 409, renovam o prazo.

## Componentes e fluxo

```text
ClienteGui / Cliente (console)
  → ClienteTcp
  → TCP · JSON UTF-8 · LF
  → ServidorTcp
  → UsuarioService
  → SalaService ou ReservaService
  → RepositorioMySql
  → MySQL/MariaDB · InnoDB
```

| Componente | Responsabilidade |
|---|---|
| `ClienteGui`, `PainelOperacoes`, `OperacoesCliente` | Conexão, formulários de conta, administração, salas, agenda e reservas. Formulários usam os campos e restrições do contrato. |
| `ServidorGui`, `PainelMensagens` | Início/parada do TCP, sessões ativas e painéis de tráfego e eventos. Os painéis gráficos ocultam senha, token, hash e salt. |
| `ClienteTcp`, `ServidorTcp`, `Protocolo` | Enquadramento TCP, UTF-8, correspondência entre pedidos e respostas, timeout e reconexão. Uma thread por conexão no servidor. |
| `Contrato`, `ValidacaoResposta` | Validação de schemas derivados do AsyncAPI e consistência de listagens. |
| `UsuarioService` | Cadastro, autenticação, exclusão de conta e whitelist determinada por sessões válidas e perfis atuais. |
| `SalaService` | CRUD de salas, grade, disponibilidade por intervalo e agenda diária. |
| `ReservaService` | Valida titularidade, capacidade, estado da sala, horários e conflitos. Exposição de reservas e cancelamento seguem as permissões oficiais. |
| `RepositorioMySql` | Leitura JDBC, operação de negócio e gravação de diferenças com commit/rollback. Mantém a sequência de IDs e a consistência entre processos. |

O cliente executa chamadas em `SwingWorker`. O servidor aceita sockets em uma thread própria e consulta sessões em outro worker, com um ciclo de um segundo. Só a EDT escreve na interface. As threads de rede colocam eventos em uma fila com histórico limitado. A tabela de sessões consulta apenas nome, e-mail e perfil das sessões válidas já confirmadas no banco.

## Operações

| Área | Operações |
|---|---|
| Conta | `register`, `login`, `logout`, `read_user`, `update_user`, `delete_user` |
| Administração | `admin_list_users`, `admin_read_user`, `admin_update_user`, `admin_delete_user` |
| Salas | `create_room`, `list_rooms`, `read_room`, `update_room`, `delete_room` |
| Reservas | `check_availability`, `create_reservation`, `list_reservations`, `read_reservation`, `update_reservation`, `delete_reservation` |

`read_room` com data lista os horários de funcionamento e seu estado. `check_availability` responde para uma faixa. `list_reservations` usa o dono por padrão. Administradores podem usar `scope: "all"`, ler e cancelar reservas de terceiros. O dono é quem pode alterar a reserva.

## Persistência e concorrência

`usuarios` guarda UUID e credenciais PBKDF2. `sessoes` referencia usuários e admite uma sessão por usuário. `salas` tem identidade numérica, capacidade e estado, com `sala_recursos` e `sala_slots` como tabelas filhas. `reservas` referencia o usuário e a sala, com data, início, fim, tópico, participantes e criação. Os slots têm dia, turno e aula, como `2M1` para segunda-feira às 07:30. O intervalo ocupa todas as aulas cobertas, inclusive quando cruza intervalos da grade.

Toda mutação da aplicação adquire o mesmo `SELECT ... FOR UPDATE` na linha de `controle_transacoes` em InnoDB. A leitura do estado, a decisão e os comandos SQL acontecem com esse lock retido. Com isolamento `READ COMMITTED`, o segundo atendimento lê a reserva confirmada pelo primeiro antes de decidir. Só há sobreposição quando o novo início é anterior ao fim existente e o novo fim é posterior ao início existente. Intervalos adjacentes são permitidos. Um 409 mantém a reserva original. Uma falha JDBC reverte as escritas e libera o lock antes de o servidor enviar 500.

O lock global já existia na EP-2 e protege reserva, cancelamento, alterações de sala, cadastros e sessões com a mesma ordem de aquisição. Também vale em JVMs distintas que compartilham o banco. O custo é serializar as operações de negócio, até quando envolvem salas diferentes. O monitor de sessões usa um `SELECT` separado, com leitura de linhas confirmadas. Escritas diretas por SQL precisam respeitar as regras de negócio da aplicação.

## Atualização de um banco existente

O schema da EP-2 já continha as tabelas do domínio. A migração `003-ep3.sql` acrescenta o índice de último uso da sessão e pode ser reaplicada sem recriar tabelas. Recursos legados fora da expressão regular nova permanecem gravados. A resposta apresenta os recursos que o contrato 2.9.2 consegue representar. Um administrador pode usar o formulário de atualização para substituí-los por nomes válidos. Endereços legados acima de 100 caracteres permanecem no banco e precisam de revisão pelo responsável para permitir login pela versão nova. Uma listagem que incluir esse e-mail legado devolve o 500 previsto no contrato até a regularização. Use estas consultas para localizar os registros no banco.

```sql
SELECT id, nome FROM usuarios WHERE CHAR_LENGTH(email) > 100;
SELECT sala_id, ordem FROM sala_recursos
WHERE recurso = '0' OR recurso NOT REGEXP '^[A-Za-z0-9 -]{1,30}$';
```

A validação em MySQL, MariaDB, TCP e Swing está documentada em [EP3-TESTES.md](EP3-TESTES.md).

## Arquivos da entrega

- A interface do servidor e os painéis de mensagens foram adicionados em `ServidorGui.java`, `PainelMensagens.java`.
- Os testes novos estão em `SuporteEp3.java`, `TesteEp3.java`, `TesteConcorrenciaEp3.java`, `TesteGuiEp3.java`.
- A entrega também acrescenta `sql/migrations/003-ep3.sql`, `EP3-RELATORIO.md`, `EP3-TESTES.md`, `EP3-ROTEIRO-AVALIACAO.md`. O recurso `contrato-2.9.2.json` substitui `contrato-2.8.0.json`.
- O código atualizado está em `ClienteGui.java`, `ClienteTcp.java`, `Contrato.java`, `OperacoesCliente.java`, `PainelOperacoes.java`, `Protocolo.java`, `RepositorioMySql.java`, `RepositorioUsuarios.java`, `ReservaService.java`, `SalaService.java`, `Servidor.java`, `ServidorTcp.java`, `UsuarioService.java`, `ValidacaoResposta.java`.
- A suíte de regressão atualizou `TesteComunicacao.java`, `TesteEp1.java`, `TesteEp2.java`, `TesteGui.java`, `TesteGuiEp2.java`.
- Foram atualizados os arquivos de configuração, documentação e execução `README.md`, `docs/asyncapi.yaml`, `docs/INTEROPERABILIDADE.md`, `sql/schema.sql`, `build.xml`, `nbproject/project.xml`, `testar.sh`, `testar.ps1`, `tools/gerar-contrato.py`, `tools/testar-protocolo.py`.
