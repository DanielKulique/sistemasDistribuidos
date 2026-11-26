# EP-3 — Reserva de salas com MySQL e TCP

Projeto com JDK 17 ou superior, interfaces Swing independentes, TCP e MySQL/MariaDB via JDBC. Os JARs de Gson e MariaDB Connector/J já estão em `lib/`. O servidor e a execução integrada do NetBeans usam `RepositorioMySql`. O repositório JSON atende aos testes legados de arquivo. [Roteiro da avaliação no Windows/XAMPP](docs/ROTEIRO-AVALIACAO-WINDOWS.md) · [Roteiro geral da EP-3](docs/EP3-ROTEIRO-AVALIACAO.md).

## Protocolo fixado

A implementação segue o AsyncAPI oficial **2.11.0**, publicado em **26/11/2026** no commit `8be511bd87f185a8e26f0d1577d002aadde997f3`. O SHA-256 do YAML é `4ac884c4ea62ff68ce612bb8ce4030e40c1c497f7f3647703b07c2cd27a7d6fc`. [Protocolo publicado](https://pedrosalvatori.github.io/protocolo-reserva-salas/) · [Fonte fixada](https://raw.githubusercontent.com/pedrosalvatori/protocolo-reserva-salas/8be511bd87f185a8e26f0d1577d002aadde997f3/asyncapi.yaml) · [Cópia local](docs/asyncapi.yaml).

`src/main/resources/contrato-2.11.0.json` deriva desse YAML e acompanha a aplicação. Para regenerá-lo, execute `python3 tools/gerar-contrato.py` com PyYAML. Python e Node.js são opcionais para a aplicação. [Relatório de conformidade 2.11.0](docs/RELATORIO-CONFORMIDADE-PROTOCOLO-2.11.0.md).

## Windows institucional e launchers da EP-2

Copie **todo o projeto**, incluindo `lib/`, para uma pasta em que seu usuário possa escrever. Disponibilize um **JDK 17+** no PATH da sessão. Em uma VM com MySQL/MariaDB já ativo e banco previamente preparado, abra um terminal comum, entre na pasta do projeto e execute:

```bat
preparar-ep2.cmd
servidor-ep2.cmd 26000
```

Em outro terminal:

```bat
cliente-ep2.cmd 127.0.0.1 26000
```

Para conectar a outra máquina: `cliente-ep2.cmd 10.20.50.X 26000`, substituindo o endereço pelo IP do servidor. O cliente usa o Swing existente e **não precisa de banco nem configuração MySQL na máquina cliente**. Os launchers continuam mostrando todos os logs `C -> S {...}` / `S -> C {...}`. A porta TCP Java padrão desses launchers é **26000**; os scripts antigos preservam seu comportamento.

Os `.cmd` usam `%~dp0` para localizar o projeto e chamam `powershell.exe -NoProfile -ExecutionPolicy Bypass -File ...`. O bypass vale somente para aquele processo, inclusive a compilação filha. Não há alteração permanente de ExecutionPolicy, pedido de UAC, instalação, gerenciamento de serviços ou encerramento de processos que ocupem portas. Uma política institucional de grupo (`MachinePolicy`/`UserPolicy`) pode ter precedência sobre o parâmetro por processo; nesse caso o erro deve ser encaminhado à instituição, sem tentar contorná-la. [Referência Microsoft](https://learn.microsoft.com/en-us/powershell/module/microsoft.powershell.core/about/about_execution_policies?view=powershell-5.1).

`preparar-ep2.cmd` verifica Java, o handshake MySQL/MariaDB no host/porta configurados, a configuração local, a compilação e o JDBC. Reutiliza o banco ativo, mesmo que o XAMPP também esteja instalado. Não inicia outro MySQL, Apache ou MongoDB. Se `config/mysql.properties` já existir, seus bytes são preservados, mesmo se uma variável de senha estiver definida. Se faltar, o script copia o exemplo e solicita a senha sem eco; alternativamente lê `EP2_MYSQL_PASSWORD` **somente na criação inicial**. Não há senha de laboratório embutida nem opção com senha fixa. Não digite senhas como argumentos de comandos nem as inclua em capturas de tela.

O arquivo segue o formato simples `host=...`, `port=...`, `database=ep1_reserva_salas`, `user=ep1`, `password=...`. A senha informada pelo script recebe os escapes de Java Properties automaticamente. Se o arquivo existente contiver um marcador de exemplo, edite-o localmente; o script não o substitui. A variável opcional não é propagada aos processos Java filhos. Os arquivos reais `config/*.properties` são ignorados pelo Git.

Diagnóstico ampliado:

```bat
preparar-ep2.cmd --diagnostico
```

Mostra versão/caminho do Java, raiz do projeto, endereço/porta do banco, usuário, presença da configuração, driver e classes, processo da porta quando a consulta for permitida, versão real do banco e resultado JDBC. Não imprime a senha nem o conteúdo de `mysql.properties`. O teste opcional de infraestrutura verifica as oito tabelas, suas colunas, InnoDB, as linhas de controle e `SELECT/INSERT/UPDATE/DELETE`. Os comandos DML possuem `WHERE 1=0`, afetam zero linhas e são finalizados com rollback; não cadastram usuários/salas/reservas nem reinicializam o admin. A conexão simples continua disponível sem essa opção.

Se o preparo falhar:

| Erro | Providência do usuário comum |
|---|---|
| Java ausente/antigo ou `javac` ausente | Disponibilizar um JDK 17+ permitido pela instituição no PATH da sessão. O script não instala Java. |
| Banco inacessível ou porta com outro protocolo | Conferir host/porta com a equipe da VM. Se o MySQL do XAMPP já estiver ativo, reutilizá-lo. Não iniciar outra instância, matar o processo ou mexer em serviços protegidos. |
| Autenticação recusada | Conferir `user/password` no arquivo local, sem publicar seu conteúdo. |
| Banco/tabelas/colunas ausentes, motor diferente de InnoDB ou linha de controle ausente | Solicitar uma única preparação/revisão de `sql/schema.sql` por quem já tem permissão no banco. |
| Permissões insuficientes | Solicitar `SELECT`, `INSERT`, `UPDATE`, `DELETE` nas tabelas de `ep1_reserva_salas` para a conta da aplicação. Não é necessário root na execução normal. |
| Porta Java ocupada | Usar outra porta em ambos os launchers; nenhum processo será encerrado. |
| Driver ausente | Copiar a pasta `lib/` completa junto do projeto. |

O preparo retorna código diferente de zero se faltar algo. Ele não executa `CREATE USER`, `GRANT`, DDL ou limpeza de dados. A criação inicial do admin permanece no Java, ao iniciar o servidor. Repetir o preparo não apaga nem reseta dados. Para apresentar: [roteiro de testes manuais EP-2](docs/TESTES_MANUAIS_EP2.md).

## Preparação do MySQL/MariaDB

Esta seção é para quem prepara a infraestrutura uma única vez, com uma conta MySQL já autorizada. **Não é uma exigência de privilégios administrativos do Windows para executar a aplicação.** Na VM com banco/tabelas e conta já disponíveis, basta a seção anterior.

1. No XAMPP Control Panel, clique em **Start** na linha **MySQL** e confira o host e a porta. Se a VM já tiver uma instância ativa, use o host e a porta configurados. Em Linux, o mesmo schema funciona com um serviço MySQL/MariaDB local.
2. Execute **sql/schema.sql** com uma conta MySQL que já tenha permissão para essa preparação. No Bash, a partir da raiz: `mysql -u CONTA_DE_PREPARACAO -p < sql/schema.sql`. No Windows, `C:\xampp\mysql\bin\mysql.exe` pode ser usado, caso exista; o caminho do projeto continua relativo à sua própria raiz.
   Para reaproveitar um banco existente, encerre todas as instâncias do servidor e aplique as migrações idempotentes com a conta de preparação. A 003 acrescenta o índice de sessões. A 004 habilita a trava de contas usada pelo protocolo 2.10.0. Ambas preservam os registros existentes.

   ```bash
   mysql -u CONTA_DE_PREPARACAO -p ep1_reserva_salas < sql/migrations/003-ep3.sql
   mysql -u CONTA_DE_PREPARACAO -p ep1_reserva_salas < sql/migrations/004-protocolo-2.10.0.sql
   ```

3. Se ainda não houver conta para a aplicação, crie-a com as permissões de leitura e escrita. Exemplo para o banco local do XAMPP:

```sql
CREATE USER 'ep1'@'localhost' IDENTIFIED BY 'ESCOLHA_UMA_SENHA_LOCAL';
GRANT SELECT, INSERT, UPDATE, DELETE
    ON ep1_reserva_salas.* TO 'ep1'@'localhost';
```

A senha acima é um marcador, não uma credencial. Para acesso a um MySQL em contêiner, o host da conta deve corresponder à origem vista pelo banco. A instância de desenvolvimento foi publicada somente em `127.0.0.1:3306` e usa uma conta `ep1` própria. A aplicação não usa root e não executa DDL automaticamente.

4. Use `config/mysql.properties.example` como modelo de **config/mysql.properties**:

```properties
host=127.0.0.1
port=3306
database=ep1_reserva_salas
user=ep1
password=SUA_SENHA_LOCAL
```

Ajuste a porta conforme o banco. A porta **3306** é do MySQL; **5000** será a do servidor TCP Java. Uma senha vazia é representada por `password=`. As propriedades são UTF-8; uma barra invertida literal deve ser escrita como `\\`, conforme o formato Java Properties. Os arquivos reais de configuração são ignorados pelo Git. As chaves antigas `jdbc.url`, `jdbc.user` e `jdbc.password` não são utilizadas.

O driver local é **MariaDB Connector/J 3.5.11**, compatível com MySQL e MariaDB. A URL gerada é `jdbc:mariadb://host:port/database`, inclusive para MySQL. O `DriverManager` o descobre automaticamente; não é necessário `Class.forName`. Para o primeiro login TCP local no MySQL 8, a recuperação da chave RSA é habilitada somente em `localhost` e `127.0.0.1`.

## Compilar e verificar a conexão

Bash/Linux/Git Bash:

```bash
./build.sh --classes-only
java -cp 'build/classes:lib/*' br.edu.utfpr.sd.ep1.TesteConexaoMySql
```

PowerShell/Windows (bypass restrito ao processo):

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\build.ps1 -SomenteClasses
java -cp 'build/classes;lib/*' br.edu.utfpr.sd.ep1.TesteConexaoMySql
```

O diagnóstico deve mostrar conexão válida, versão real, banco `ep1_reserva_salas` selecionado e conexão fechada corretamente. Ele não cria tabelas. Com Ant: `ant test-mysql`. Se aparecer `No suitable driver`, confira `lib/mariadb-java-client-3.5.11.jar` e o classpath. A pasta `lib/` deve acompanhar os JARs.

Para conferir também schema/permissões, sem modificar registros: `java -cp "build/classes;lib/*" br.edu.utfpr.sd.ep1.TesteConexaoMySql config/mysql.properties --verificar-ep2` (no Linux, use `:` no classpath). Os launchers fazem essa checagem automaticamente.

## Dados de demonstração para a avaliação

Em um banco limpo, a carga explícita cria **6 laboratórios ativos** (`Laboratorio 01` a `Laboratorio 06`), capacidade 30, computadores, projetor e **102 slots UTFPR por laboratório** (6 dias × 17 aulas, **612 slots**). A carga prepara **33 usuários comuns mais o administrador inicial, totalizando 34 contas**. O banco começa sem reservas.

| Contas de demonstração | E-mail | Senha |
|---|---|---|
| Administrador inicial, quando o banco ainda não possui admin | `admin@admin.com` | `admin` |
| Usuários comuns `demolabaa` a `demolabaz` e `demolabba` a `demolabbg` | `<usuário>@ep3.example.com`, por exemplo `demolabaa@ep3.example.com` | `DemoEP3211` |

A carga reutiliza as validações e o cadastro JDBC do aplicativo. O banco guarda PBKDF2-HMAC-SHA256 com salt individual, inclusive para as contas de teste. Repetir a carga preserva contas que já ocupam o nome ou o e-mail e salas que já ocupam o nome. Senhas, salas e reservas existentes são preservadas. A reinicialização do servidor preserva as exclusões feitas pelo avaliador.

**Linux.** Com MySQL/MariaDB ativo, importe o schema se for um banco novo, prepare a conta JDBC como descrito acima e edite `config/mysql.properties`. Execute na raiz do projeto.

```bash
mysql -u CONTA_DE_PREPARACAO -p < sql/schema.sql
./build.sh --classes-only
java -cp 'build/classes:lib/*' br.edu.utfpr.sd.ep1.DadosAvaliacao config/mysql.properties
```

**Windows com XAMPP.** Inicie o MySQL pelo painel do XAMPP. Em um banco novo, importe o schema pelo Prompt de Comando na raiz do projeto e prepare a conta JDBC.

```bat
C:\xampp\mysql\bin\mysql.exe -u CONTA_DE_PREPARACAO -p < sql\schema.sql
```

Confira a porta e a conta em `config/mysql.properties`. Compile e execute a carga no PowerShell.

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\build.ps1 -SomenteClasses
java -cp 'build/classes;lib/*' br.edu.utfpr.sd.ep1.DadosAvaliacao config/mysql.properties
```

Em bancos existentes já atualizados até a migração 004, execute a compilação e a carga. A versão 2.11.0 usa as tabelas atuais. O comando imprime os totais criados e preservados. Em banco limpo deve indicar 33 usuários e 6 laboratórios criados. Uma segunda execução deve indicar zero novos registros.

## Iniciar servidor e cliente

Com a configuração local de banco pronta, execute na raiz do projeto:

```bash
./build.sh --classes-only
./servidor.sh --gui 5000 config/mysql.properties
```

Clique em **Iniciar** no servidor. Abra dois terminais independentes e rode `./cliente.sh 127.0.0.1 5000` em cada um. Em outro computador, use o IP da máquina servidora no lugar de `127.0.0.1`. O cliente precisa de JDK e `lib/`. O endereço e a porta também são editáveis na interface até conectar ou iniciar uma sessão.

No PowerShell, execute em três terminais:

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\servidor.ps1 --gui 26000 config/mysql.properties
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\cliente.ps1 127.0.0.1 26000
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\cliente.ps1 127.0.0.1 26000
```

Use `./servidor.sh 5000 config/mysql.properties` para o servidor TCP em terminal e `./cliente.sh --console 127.0.0.1 5000` para o cliente em terminal. Os launchers legados continuam disponíveis.

### NetBeans e Ant

Abra a pasta com `build.xml` e `nbproject/` como projeto existente, com JDK 17 ou superior. Use **Executar servidor GUI** no menu de contexto ou `ant -Dport=5000 run-server-gui`. Para duas janelas de cliente independentes, execute `ant -Dport=5000 run-client` duas vezes. O F6 e `ant run` mantêm a execução integrada com servidor local e uma janela de cliente. `ant run-server` abre o servidor em terminal e `ant jar` empacota o projeto.

### Administrador inicial

Quando nenhum administrador existir, o servidor cria, de forma transacional e idempotente:

- Usuário: `admin`.
- E-mail: **admin@admin.com**.
- Senha: **admin**.
- Perfil: `admin`.

A senha recebe PBKDF2 e salt individual. Cadastro público sempre cria `user`. O último administrador não pode ser excluído nem rebaixado. Se uma conta comum legada já ocupar o nome ou e-mail do admin inicial, o servidor registra um aviso e inicia com as contas existentes. O responsável pelo banco pode revisar o conflito.

## Consultar salas e agendas

Em **Salas e agenda → Consultar salas e agendas**, mantenha **Todas as salas** ou selecione/digite o número de um laboratório. Deixe a data em branco para ver os dados de cadastro. Preencha uma data no formato `AAAA-MM-DD` para ver as agendas. O console oferece as mesmas opções em **5 - Salas → 3 - Consultar salas e agendas**, com Enter para consultar todas.

Com data, a consulta coletiva identifica a sala em cada linha de horário e mantém visíveis as salas sem funcionamento no dia. Todos os usuários autenticados veem quem reservou. O identificador aparece para administradores e para o titular. A GUI esconde horários livres de hoje que já começaram na apresentação. O servidor devolve a agenda integral. O limite de 8192 bytes vale para requisições. Os clientes leem também respostas maiores até LF.

## Operações e interface

| Área | Operações |
|---|---|
| Própria conta | `register`, `login`, `logout`, `read_user`, `update_user`, `delete_user` |
| Administração | `admin_list_users`, `admin_read_user`, `admin_update_user`, `admin_delete_user` |
| Salas | `create_room`, `list_rooms`, `read_room`, `update_room`, `delete_room` |
| Disponibilidade e reservas | `check_availability`, `create_reservation`, `list_reservations`, `read_reservation`, `update_reservation`, `delete_reservation` |

Na GUI, use **Minha conta**, **Usuários — ADM**, **Salas e agenda** e **Reservas**. Os resultados aparecem em tabelas. Os painéis Swing separam pedidos, respostas e eventos, com senha e token ocultos. O console legado mantém seu formato de diagnóstico. O formulário de sala oferece uma grade de dias e aulas UTFPR. No console, informe códigos separados por vírgula, como `2M1,2M2,3T1`.

Os horários seguem exatamente o contrato: `2M1` significa segunda-feira, manhã, aula 1 (07:30–08:20). São aceitos dias 2 a 7, M1–M6, T1–T6 e N1–N5. A reserva deve começar e terminar nos limites das aulas. Domingo e horários fora dos slots não ficam disponíveis. `read_room` com data mostra a agenda, o responsável e os identificadores permitidos para o solicitante.

`room_status=inactive` bloqueia novas reservas, preservando as existentes. `available` é calculado por sala, data e período. `slots` ausente ou vazio na atualização mantém a grade; uma lista preenchida a substitui. `resources` ausente ou `[]` mantém a lista. Use `["0"]` no protocolo ou digite `0` no formulário para remover todos os recursos. Campos escalares vazios em atualização mantêm o valor anterior.

Na aba **Reservas**, consulte por ID ou liste as próprias reservas. Altere sala, data, horário, tópico ou participantes pelo formulário. A troca mantém o ID e libera a faixa anterior no mesmo commit. Para encurtar uma reserva em andamento, deixe o início vazio e escolha um fim futuro. Use **Cancelar reserva e liberar sala** para liberar a faixa inteira. A GUI esconde as aulas que já começaram ao mostrar as vagas de hoje.

As permissões são verificadas no servidor. A whitelist de admin é reconstruída dentro de cada transação a partir dos tokens válidos e dos perfis atuais. Promoção/rebaixamento vale sem novo login; para atualizar a aba visível do cliente após mudança de perfil, consulte novamente Minha conta. Logout, expiração e exclusão removem o poder administrativo. O token continua associado ao UUID ao renomear um usuário.

## Arquitetura e persistência

```text
Cliente Swing ou console → ClienteTcp → TCP/JSON → ServidorTcp
  → UsuarioService (autenticação e administração)
  → SalaService / ReservaService
  → RepositorioUsuarios → RepositorioMySql → MySQL/InnoDB
```

`Servidor` monta os componentes e `ServidorTcp` mantém uma thread por conexão. No InnoDB, as mutações de agenda obtêm lock da sala envolvida. Uma transferência bloqueia origem e destino por ID numérico crescente. O repositório lê o estado após os locks, grava apenas os registros alterados e aplica commit ou rollback. A trava de contas é compartilhada durante operações de salas e reservas e exclusiva durante mutações de contas e sessões completas. O contador de IDs só é bloqueado no fechamento de uma criação bem-sucedida.

| Tabela | Finalidade |
|---|---|
| `usuarios` | UUID, nome único, e-mail, hash/salt, perfil e criação |
| `sessoes` | Token único, uma sessão por usuário, último uso e FK com cascata |
| `salas` | Identidade numérica, nome único, capacidade, localização e situação |
| `sala_recursos` | Recursos da sala, preservando a ordem da lista |
| `sala_slots` | Horários UTFPR da sala, sem duplicatas |
| `reservas` | Usuário/sala, data, intervalo, assunto, participantes e criação |
| `controle_transacoes` | Sequências de IDs de salas e reservas |
| `controle_contas` | Coordenação das alterações de contas e sessões com as operações de salas e reservas |

O e-mail continua `TEXT`, sem limite artificial de 255 caracteres e sem hash adicional. Sua unicidade é validada pelo Service e pelo repositório na seção crítica. Escritas externas que ignorem esse fluxo podem violar essa regra; a tabela não tem `UNIQUE(email)`. Remover um usuário elimina suas sessões e todas as reservas, passadas e futuras. Salas com reservas ainda não encerradas não podem ser excluídas.

## Transporte e erros

JSON estrito UTF-8, uma linha terminada por LF. Uma resposta por requisição, na ordem e na mesma conexão, inclusive após erros. O limite de 8192 bytes só se aplica às requisições. Campos escalares são strings; arrays seguem o contrato. Token: 64 hexadecimais, validade de 30 minutos sem uso. A conexão TCP fecha após 300 segundos de inatividade sem invalidar o token.

O cliente reconecta e reenvia uma vez em falhas de transporte. Respostas completas inválidas não provocam reenvio. Sem identificador de requisição no protocolo, uma resposta perdida pode deixar o resultado incerto, por exemplo um login repetido recebe 409. O cliente lê respostas completas até LF. A interface do servidor atualiza a lista de sessões pelo banco a cada segundo enquanto está ativa. Erros enviados ao cliente não incluem SQL nem stack trace.

## Testes

Prepare um banco **separado**, chamado exatamente `ep1_reserva_salas_teste`, com as mesmas tabelas. Uma forma de gerar o SQL, sem alterar o esquema principal:

```bash
./build.sh --classes-only
python3 -c "from pathlib import Path; Path('build/schema-test.sql').write_text(Path('sql/schema.sql').read_text().replace('ep1_reserva_salas','ep1_reserva_salas_teste'))"
mysql -u CONTA_DE_PREPARACAO -p < build/schema-test.sql
```

Essa preparação é separada e feita por quem já tem permissão no banco. Os launchers não criam configuração, banco ou conta de testes automaticamente. No Windows, use `python` se esse for o nome disponível e importe `build/schema-test.sql` com um cliente MySQL autorizado. Crie a conta de testes com uma senha local:

```sql
CREATE USER 'ep1_teste'@'localhost' IDENTIFIED BY 'ESCOLHA_OUTRA_SENHA_LOCAL';
GRANT SELECT, INSERT, UPDATE, DELETE
    ON ep1_reserva_salas_teste.* TO 'ep1_teste'@'localhost';
```

Para atualizar uma base de testes existente, aplique as mesmas migrações indicando explicitamente `ep1_reserva_salas_teste`. Configure `config/mysql-test.properties` conforme o exemplo correspondente. As baterias MySQL recusam outro nome de banco, usam lock para impedir execuções simultâneas e limpam os dados de testes ao terminar. Elas não devem apontar para o banco da aplicação. Os testes legados de arquivo usam exclusivamente o caminho protegido `build/ep1-teste.json`.

Com ambiente gráfico, execute a bateria completa e o testador oficial na mesma sequência:

```bash
./testar.sh --oficial config/mysql-test.properties
```

Use `./testar.sh --sem-gui config/mysql-test.properties` para as baterias de terminal e banco. Use `./testar.sh --sem-banco --sem-gui` para executar em ambiente sem MySQL e sem tela. O testador oficial requer Node.js 18+, Python 3 e internet para a primeira execução.

No PowerShell, use `powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\testar.ps1`. No NetBeans, use **Test Project**. Os alvos Ant incluem `ant test`, `ant test-ep3` e `ant test-ep3-db`. Passe `-Dmysql.test.config=config/outro-teste.properties` para indicar a configuração isolada.

Os comandos detalhados, resultados e evidências estão em [EP3-TESTES.md](docs/EP3-TESTES.md). A ordem para apresentar com dois clientes e os horários de demonstração estão em [EP3-ROTEIRO-AVALIACAO.md](docs/EP3-ROTEIRO-AVALIACAO.md).
