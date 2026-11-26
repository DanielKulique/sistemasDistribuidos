# EP-3 no Windows com PowerShell e XAMPP

Este roteiro usa **Windows PowerShell 5.1**, **JDK 17**, o módulo **MySQL do XAMPP com MariaDB 10.4.32** e o protocolo **2.11.0**. Execute os blocos em ordem, começando em um PowerShell comum. Os exemplos usam **3306 para o MariaDB** e **26000 para o servidor Java/TCP**. [Distribuição do XAMPP com MariaDB 10.4.32](https://www.apachefriends.org/blog/new_xampp_20231119.html).

## 1. Obter o projeto e selecionar o JDK

Copie `EP3-2.11.0-Windows.zip` para Downloads. O ZIP leva a árvore da avaliação, incluindo `src`, `lib`, `sql` e os lançadores. Uma cópia já extraída dessa mesma árvore pode ser usada a partir do `Set-Location`.

```powershell
$zip = Join-Path $HOME 'Downloads\EP3-2.11.0-Windows.zip'
$destino = Join-Path $HOME 'EP3-avaliacao'
Expand-Archive -LiteralPath $zip -DestinationPath $destino
Set-Location -LiteralPath (Join-Path $destino 'ep3-reserva-salas')

$jdk = Read-Host 'Caminho completo da pasta do JDK 17 (sem bin)'
$env:JAVA_HOME = $jdk
$env:Path = "$(Join-Path $jdk 'bin');$env:Path"
$java = Join-Path $jdk 'bin\java.exe'
$javac = Join-Path $jdk 'bin\javac.exe'
& $java -version
& $javac -version
$PSVersionTable.PSVersion

$sha = '4ac884c4ea62ff68ce612bb8ce4030e40c1c497f7f3647703b07c2cd27a7d6fc'
if ((Get-FileHash .\docs\asyncapi.yaml -Algorithm SHA256).Hash -ine $sha) {
    throw 'O contrato desta copia difere do AsyncAPI oficial 2.11.0.'
}
```

Confira que `java` e `javac` mostram 17. O checksum é o do YAML oficial, commit `8be511bd87f185a8e26f0d1577d002aadde997f3`. Git, Python, Node.js e NetBeans são opcionais para a demonstração. [YAML oficial](https://pedrosalvatori.github.io/protocolo-reserva-salas/asyncapi.yaml) · [Commit](https://github.com/pedrosalvatori/protocolo-reserva-salas/commit/8be511bd87f185a8e26f0d1577d002aadde997f3).

## 2. Iniciar e conferir o MariaDB do XAMPP

Se o XAMPP estiver em outro diretório, ajuste `$xampp`. Execute primeiro o bloco que abre o painel.

```powershell
$xampp = 'C:\xampp'
$mysql = Join-Path $xampp 'mysql\bin\mysql.exe'
$dump = Join-Path $xampp 'mysql\bin\mysqldump.exe'
Start-Process (Join-Path $xampp 'xampp-control.exe')
```

Clique em **Start** na linha **MySQL** e confira a porta mostrada. Reaproveite a instância do laboratório se já estiver ativa. Volte ao PowerShell e use a porta real em `$portaDb`.

```powershell
$portaDb = 3306
$portaTcp = 26000
$banco = 'ep1_reserva_salas'
$contaDdl = 'root'  # use a conta de preparacao autorizada no laboratorio
$ddl = @('--protocol=TCP', '-h', '127.0.0.1', '-P', "$portaDb", '-u', $contaDdl, '-p')

Test-NetConnection 127.0.0.1 -Port $portaDb
& $mysql @ddl -e 'SELECT VERSION() AS versao, @@port AS porta, CURRENT_USER() AS conta;'
if ($LASTEXITCODE -ne 0) { throw 'Falha ao conectar com a conta de preparacao.' }
```

Digite a senha da conta MariaDB quando solicitada. Para uma conta local sem senha, pressione Enter. Confira `10.4.32-MariaDB` e a porta real antes de avançar.

## 3. Preparar o schema

Escolha **3A** para um banco novo ou **3B** para um banco existente compatível com EP-2 ou posterior. Depois faça **3C**.

### 3A. Banco limpo

```powershell
$existe = & $mysql @ddl -N -B -e "SELECT SCHEMA_NAME FROM information_schema.SCHEMATA WHERE SCHEMA_NAME='$banco';"
if ($LASTEXITCODE -ne 0) { throw 'Falha ao verificar se o banco existe.' }
if ($existe) { throw 'O banco ja existe. Siga a etapa 3B.' }

& $mysql @ddl --abort-source-on-error -e 'source sql/schema.sql'
if ($LASTEXITCODE -ne 0) { throw 'Falha na criacao do schema.' }
```

### 3B. Banco existente com preservação de dados

Encerre todas as instâncias Java servidoras que usam esse banco. O MariaDB continua ativo. Se o banco tiver outro nome, ajuste `$banco` e, na etapa 3C, use esse mesmo nome no arquivo JDBC. As migrações pressupõem as tabelas da EP-2.

```powershell
$tabelas = @(& $mysql @ddl -N -B $banco -e 'SHOW TABLES;')
if ($LASTEXITCODE -ne 0) { throw 'Nao foi possivel abrir o banco existente.' }
$baseEp2 = @('controle_transacoes','usuarios','sessoes','salas','sala_recursos','sala_slots','reservas')
if ($baseEp2 | Where-Object { $_ -notin $tabelas }) {
    throw 'A base ainda nao possui as tabelas da EP-2. Confirme a origem do schema.'
}

New-Item -ItemType Directory -Path .\build -Force | Out-Null
$backup = "build/backup-$banco-$(Get-Date -Format 'yyyyMMdd-HHmmss').sql"
& $dump @ddl --single-transaction --quick "--result-file=$backup" --databases $banco
if ($LASTEXITCODE -ne 0 -or !(Test-Path -LiteralPath $backup) -or (Get-Item -LiteralPath $backup).Length -eq 0) {
    throw 'Backup incompleto. Resolva a falha antes de migrar.'
}

& $mysql @ddl --abort-source-on-error $banco -e 'source sql/migrations/003-ep3.sql'
if ($LASTEXITCODE -ne 0) { throw 'Falha na migracao 003.' }
& $mysql @ddl --abort-source-on-error $banco -e 'source sql/migrations/004-protocolo-2.10.0.sql'
if ($LASTEXITCODE -ne 0) { throw 'Falha na migracao 004.' }
& $mysql @ddl $banco -e "SHOW INDEX FROM sessoes WHERE Key_name='idx_sessoes_ultimo_uso'; SELECT id FROM controle_contas;"
```

A 003 garante o índice de sessões. A 004 garante a tabela e a linha de controle. Ambas podem ser reaplicadas e preservam as linhas de usuários, salas, reservas, sessões e sequências. A versão 2.11.0 usa esse schema. Guarde o dump localmente, pois ele contém dados do banco.

### 3C. Conta JDBC e configuração

Reutilize a conta MariaDB da aplicação se ela já tiver acesso ao banco com `SELECT, INSERT, UPDATE, DELETE`. Caso precise criar uma, abra uma sessão com a conta autorizada.

```powershell
& $mysql @ddl
```

No prompt do MariaDB, use o exemplo abaixo, substituindo `ESCOLHA_UMA_SENHA_LOCAL` por uma senha do laboratório. Para conta já existente, o `IF NOT EXISTS` preserva a senha. Use o nome efetivo do banco no `GRANT`. A identidade `'ep1'@'127.0.0.1'` é para a conexão JDBC por TCP local.

```sql
CREATE USER IF NOT EXISTS 'ep1'@'127.0.0.1' IDENTIFIED BY 'ESCOLHA_UMA_SENHA_LOCAL';
GRANT SELECT, INSERT, UPDATE, DELETE ON ep1_reserva_salas.* TO 'ep1'@'127.0.0.1';
EXIT;
```

De volta ao PowerShell, copie o exemplo somente se a configuração estiver ausente.

```powershell
if (!(Test-Path -LiteralPath .\config\mysql.properties)) {
    Copy-Item .\config\mysql.properties.example .\config\mysql.properties
}
Start-Process notepad.exe -ArgumentList '.\config\mysql.properties' -Wait
```

Confira os valores abaixo e salve em **UTF-8 sem BOM**. O campo `password` é a senha **MariaDB/JDBC**. Use `password=` quando a conta realmente não tiver senha. Em Java Properties, escreva uma barra invertida literal como `\\`.

```properties
host=127.0.0.1
port=3306
database=ep1_reserva_salas
user=ep1
password=SENHA_LOCAL_DA_CONTA_JDBC
```

## 4. Compilar, verificar o JDBC e executar DadosAvaliacao

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\build.ps1 -SomenteClasses
if ($LASTEXITCODE -ne 0) { throw 'Falha na compilacao com JDK 17.' }
$cp = 'build/classes;lib/*'
& $java -cp $cp br.edu.utfpr.sd.ep1.TesteConexaoMySql .\config\mysql.properties --verificar-ep2
if ($LASTEXITCODE -ne 0) { throw 'Corrija a conexao JDBC antes de popular.' }

& $java -cp $cp br.edu.utfpr.sd.ep1.DadosAvaliacao .\config\mysql.properties
if ($LASTEXITCODE -ne 0) { throw 'Falha na carga inicial.' }
& $java -cp $cp br.edu.utfpr.sd.ep1.DadosAvaliacao .\config\mysql.properties
if ($LASTEXITCODE -ne 0) { throw 'Falha na verificacao de idempotencia.' }
```

Em banco limpo, a primeira execução indica **33 usuários comuns e 6 laboratórios**, cada um com **102 slots**. A segunda indica **zero** criados. São **34 contas** incluindo o administrador inicial. Os comandos abaixo conferem as contagens, o estado ativo e o formato dos slots sem ler senhas ou tokens.

```powershell
$conferencia = @'
SELECT s.id,s.nome,s.situacao,COUNT(ss.slot) AS slots,
       SUM(CASE WHEN ss.slot REGEXP '^[2-7](M[1-6]|T[1-6]|N[1-5])$' THEN 1 ELSE 0 END) AS validos
FROM salas s LEFT JOIN sala_slots ss ON ss.sala_id=s.id
WHERE s.nome REGEXP '^Laboratorio 0[1-6]$'
GROUP BY s.id,s.nome,s.situacao ORDER BY s.nome;
SELECT perfil,COUNT(*) AS contas FROM usuarios GROUP BY perfil;
SELECT COUNT(*) AS reservas FROM reservas;
'@
& $mysql @ddl $banco -e $conferencia
```

Em banco limpo, a saída esperada são seis linhas `active` com `102` em ambas as colunas, **33** contas `user`, **1** `admin` e **0** reservas. Em banco existente, a carga preserva registros, senhas e reservas. Um laboratório preexistente com o mesmo nome mantém sua grade. Para apresentar números exatos, use um banco limpo.

| Conta da aplicação | E-mail | Senha de demonstração |
|---|---|---|
| Cliente A, usuário comum | `demolabaa@ep3.example.com` | `DemoEP3211` |
| Cliente B, usuário comum | `demolabab@ep3.example.com` | `DemoEP3211` |
| Demais usuários comuns | `demolabac` a `demolabaz` e `demolabba` a `demolabbg`, no domínio `ep3.example.com` | `DemoEP3211` |
| Admin inicial em banco limpo | `admin@admin.com` | `admin` |

Em banco reaproveitado, use a senha vigente das contas preservadas e um administrador existente.

## 5. Abrir as três janelas e conferir conexão, logs e layout

Execute estes comandos no PowerShell da preparação. Cada comando abre um terminal próprio, herda o JDK selecionado e mantém visíveis os logs. Inicie cada processo pela ordem abaixo para evitar compilações simultâneas.

**Terminal servidor.** No Swing, confirme `26000` no campo **Porta TCP** ou digite a porta escolhida. Clique em **Iniciar** e aguarde **Servidor ativo na porta 26000**.

```powershell
Start-Process powershell.exe -WorkingDirectory $PWD.Path -ArgumentList @(
    '-NoProfile','-NoExit','-ExecutionPolicy','Bypass','-File','.\servidor.ps1',
    '--gui',"$portaTcp",'.\config\mysql.properties')
```

**Cliente A.** Confira **Endereço** e **Porta** na GUI, clique em **Conectar** e entre com a conta A. Em outra máquina, use o IPv4 da máquina servidora, obtido nela com `Get-NetIPAddress -AddressFamily IPv4`, e mantenha a mesma porta TCP.

```powershell
$ipServidor = '127.0.0.1'
Test-NetConnection $ipServidor -Port $portaTcp
Start-Process powershell.exe -WorkingDirectory $PWD.Path -ArgumentList @(
    '-NoProfile','-NoExit','-ExecutionPolicy','Bypass','-File','.\cliente.ps1',
    $ipServidor,"$portaTcp")
```

**Cliente B.** Espere o cliente A abrir e então repita a abertura em outro processo. Entre com a conta B.

```powershell
Start-Process powershell.exe -WorkingDirectory $PWD.Path -ArgumentList @(
    '-NoProfile','-NoExit','-ExecutionPolicy','Bypass','-File','.\cliente.ps1',
    $ipServidor,"$portaTcp")
```

1. Confirme que os dois nomes aparecem automaticamente em **Usuários logados** no servidor. Em **Minha conta**, acione **Consultar cadastro** e mostre a requisição e a resposta nas abas de mensagens do cliente e do servidor. Mostre as mesmas linhas `C -> S` e `S -> C` nos respectivos terminais, com senha e token ocultos.
2. Confira visualmente barra de conexão, abas, tabelas, botões e rodapé na resolução real do laboratório. Abra **Consultar salas e agendas** e **Reservar sala** e confira os botões de confirmação do diálogo. Use a rolagem de **Minha conta** e dos formulários. Arraste o divisor para ampliar a área de resultados e ajuste colunas pelas bordas dos cabeçalhos. Alterne entre as janelas com Alt+Tab.
3. Para provar o uso da porta informada, mostre o valor nos campos e a porta da linha de conexão no terminal. Se a porta configurada estiver ocupada, pare somente sua instância Java, mude para `26001` no servidor e nos dois clientes e conecte de novo.

## 6. Demonstrar consultas, reservas e concorrência

Calcule datas que funcionam mesmo em outra semana. Anote os IDs reais de **Laboratorio 01** e **Laboratorio 02** ao consultar todas as salas.

```powershell
$hoje = (Get-Date).Date
$dias = (8 - [int]$hoje.DayOfWeek) % 7
if ($dias -eq 0) { $dias = 7 }
$seg = $hoje.AddDays($dias)
"Segunda: $($seg.ToString('yyyy-MM-dd'))"
"Terca:   $($seg.AddDays(1).ToString('yyyy-MM-dd'))"
"Domingo: $($seg.AddDays(-1).ToString('yyyy-MM-dd'))"
```

### 6A. Os quatro cenários de read_room

No cliente A, abra **Salas e agenda → Consultar salas e agendas**.

| Número da sala | Data | Resultado esperado |
|---|---|---|
| **Todas as salas** | Em branco | 200 com `count` e `rooms`, seis laboratórios em banco limpo. |
| ID de **Laboratorio 01** | Em branco | 200 com os dados de cadastro e os slots da sala. |
| ID de **Laboratorio 01** | Segunda calculada | 200 com data e agenda com 17 horários. |
| **Todas as salas** | Segunda calculada | 200 com data e uma agenda por sala. Confira a resposta completa nas abas e nos terminais. |

Repita a consulta coletiva com o domingo calculado para ver as agendas vazias. Em **Consultar disponibilidade**, use o ID de **Laboratorio 01**, segunda, `07:30`–`08:20`. Em banco limpo, o resultado é `available: "true"`.

### 6B. Criar, consultar, atualizar, transferir, liberar e cancelar

| Passo | Operação no Swing | Dados e evidência |
|---|---|---|
| **R1** | A → **Reservar sala** | Laboratorio 01, segunda, `07:30`–`09:10`, tópico `Reuniao Projeto`, **4** participantes. Mostre **201** e anote o ID. |
| **R2** | A → **Listar reservas** e **Consultar reserva** | Abrangência `mine` na lista, ID de R1 na consulta. Confira sala, data, faixa e assunto. B pode ver o nome de A na agenda, com ID oculto. Se B consultar diretamente a reserva de A pelo ID, a resposta é **403**. |
| **R3** | A → **Atualizar reserva** | Mesmo ID, novo fim `08:20`, tópico `Revisao Projeto`, **3** participantes. Deixe início, destino e data vazios. Mostre **200**. B consulta disponibilidade de `08:20`–`09:10` no Laboratorio 01 e vê `true`. |
| **R4** | A → **Atualizar reserva** | Mesmo ID, destino **Laboratorio 02**, data da terça calculada. Deixe os outros campos vazios. Mostre **200**, ID preservado e sala/data novas em **Consultar reserva**. B confirma a liberação de `07:30`–`08:20` na origem. |
| **R5** | A → **Cancelar reserva e liberar sala** | Mesmo ID, confirme. Mostre **200**, lista própria sem essa reserva e `true` na consulta do intervalo `07:30`–`08:20` no Laboratorio 02 na terça. |

Com a reserva ativa, repita a consulta coletiva na data correspondente com o titular e com outro usuário. Para testar como admin, use uma terceira sessão de cliente ou faça logout de B e entre como admin. O nome de A aparece para os três perfis. O ID aparece para o titular e para o admin. Retorne ao usuário B para a disputa.

### 6C. Disputar e atualizar a lista de sessões

1. A e B abrem **Reservar sala** e preenchem **a mesma** sala (**Laboratorio 01**), **a mesma** segunda e a faixa livre **10:20–11:10**, com tópico `Disputa EP3` e **4** participantes. Confirme os dois diálogos em sequência rápida ou peça a outra pessoa para confirmar a segunda janela junto. Uma resposta é **201** e a outra é **409**. Nos logs do servidor, mostre os dois pedidos e o único ID criado.
2. Cada cliente abre **Listar reservas** com `mine`. Apenas o vencedor vê a nova reserva. Cancele-a nesse cliente. Mostre a faixa de novo livre na agenda.
3. Em B, clique em **Desconectar** e confirme que a sessão ainda aparece na lista do servidor. Reconecte, abra **Minha conta** e clique em **Sair da sessão**. Confira a remoção automática da lista. Faça logout também de A e de qualquer admin antes de clicar em **Parar** no servidor.

## 7. Checklist da ficha oficial da EP-3

| Item | Marcar na avaliação | Prova |
|---|---|---|
| a | ☐ Interface gráfica do cliente | Abra o cliente Swing e mostre Endereço, Porta e abas de mensagens. |
| b | ☐ Usuário comum consulta disponibilidade | 6A, sala, dia e faixa livre. |
| c | ☐ Usuário comum recupera suas reservas por ID | R2, ID, sala, dia e faixa. |
| d | ☐ Usuário comum cria reserva | R1, todos os campos e resposta 201. |
| e | ☐ Usuário comum atualiza reserva ou libera a sala | R3 e R4, mudança de faixa, tópico, participantes, sala e data. |
| f | ☐ Usuário comum cancela reserva ativa | R5, cancelamento e liberação visível no cliente. |
| g | ☐ Interface gráfica do servidor | Mostre campo de porta, Iniciar/Parar, sessões e mensagens. |
| h | ☐ Lista de usuários logados sempre atualizada | 5 e 6C, inclusão no login e remoção no logout sem atualizar à mão. |
| i | ☐ Servidor evita reservas duplicadas | 6C, dois clientes, um 201, um 409 e uma reserva. |
| j | ☐ Servidor responde à consulta de disponibilidade | 6A, mostre no servidor o pedido, 200 e `available`. |
| k | ☐ Servidor recupera reservas por ID | R2, mostre no servidor o pedido com ID e o retorno. |
| l | ☐ Servidor efetiva criação de reserva | R1, mostre 201, ID e ocupação na agenda. |
| m | ☐ Servidor efetiva atualização ou liberação | R3 e R4, mostre transferência com mesmo ID e liberação da origem. |
| n | ☐ Servidor cancela reserva ativa | R5, mostre 200 e disponibilidade restaurada. |

A ordem **a–n** segue `SD-BCC_EP-3_Itens-avaliados.pdf`. Antes da avaliação, confirme a entrega do protocolo e do código-fonte conforme a ficha. Durante a avaliação, mantenha visíveis as mensagens nos dois lados. Para interoperabilidade, use o IP e a porta indicados pelo avaliador e confirme a troca de mensagens com um cliente e um servidor independentes usando o contrato entregue.

## 8. Diagnóstico rápido

| Sintoma | Verificação e solução |
|---|---|
| `javac.exe` ausente ou `UnsupportedClassVersionError` | Confirme com `Get-Command java.exe,javac.exe` e com as duas versões da etapa 1. Abra os três processos a partir do PowerShell que recebeu o PATH do JDK 17. |
| `Could not find or load main class` ou `No suitable driver` | Execute na raiz do projeto. Confirme `Test-Path .\build\classes\br\edu\utfpr\sd\ep1\Servidor.class`, `Get-ChildItem .\lib\*.jar` e classpath entre aspas `'build/classes;lib/*'`. Recompile se faltar classe. |
| JDBC `1045` ou `1698` | Teste a conta MariaDB com `& $mysql --protocol=TCP -h 127.0.0.1 -P $portaDb -u ep1 -p $banco`, usando o usuário configurado no lugar de `ep1` se necessário. Confira o host definido no MariaDB, a senha e os escapes do arquivo. |
| JDBC `1044`, `1142` ou `1227` | Confira o `GRANT SELECT, INSERT, UPDATE, DELETE` no banco correto para a conta JDBC. Use a conta de preparação para operações DDL. |
| JDBC `1049`, tabela ou coluna ausente | Confira `database=` e use 3A para banco novo ou 3B para uma base a partir da EP-2. Rode `TesteConexaoMySql` antes de abrir o servidor. |
| Porta MariaDB inacessível ou porta Java ocupada | Rode `Get-NetTCPConnection -LocalPort $portaDb,$portaTcp -State Listen`. Confira o módulo MySQL e sua porta no XAMPP. Escolha outra porta TCP Java livre quando necessário e use o mesmo valor no servidor e nos clientes. |
| Cliente remoto não conecta | Rode `Test-NetConnection $ipServidor -Port $portaTcp` no cliente. Confira o IPv4 da máquina servidora, a porta da GUI e a política de rede da instituição. |
| Script bloqueado pelo PowerShell | Rode `Get-ExecutionPolicy -List`. Os launchers usam `Bypass` restrito ao processo. `MachinePolicy` e `UserPolicy` têm precedência. Se houver bloqueio institucional, mostre a saída à equipe local para seguir o procedimento autorizado. |
| Login do app recebe 401 ou 409 | Confira o e-mail de demonstração e a senha da **aplicação**. Para 409, encerre a sessão ativa naquele cliente ou aguarde a expiração. Fechar só o TCP preserva a sessão. |

[Políticas do Windows PowerShell 5.1](https://learn.microsoft.com/en-us/powershell/module/microsoft.powershell.core/about/about_execution_policies?view=powershell-5.1).

## 9. Evidência da última regressão

O YAML local coincidiu byte a byte com o publicado e com o commit oficial. Em **Linux**, o JDK **17.0.21.1** compilou o projeto, o PowerShell **7.4.14** validou a sintaxe dos scripts e executou `build.ps1`, e a regressão completa passou em **MariaDB 10.4.32** e **MySQL 8.4.11**. O testador oficial aprovou **107 de 107** casos em cada motor. A concorrência completou **1.400 requisições por motor**, sem duplicidades, timeouts ou deadlocks. A agenda coletiva dos seis laboratórios ocupou **12.758 bytes**.

No MariaDB 10.4.32 isolado, foi conferida a carga de um banco limpo e a segunda execução sem duplicatas. As migrações 003 e 004 foram aplicadas duas vezes a uma base da EP-2 com dados de exemplo. O dump das tabelas anteriores permaneceu idêntico. A bateria Swing da EP-3 aprovou **90 verificações** em áreas virtuais de **1366 × 728** e **960 × 480**, incluindo o enquadramento das janelas e a visibilidade da tabela de reservas. A conferência na resolução e escala reais do laboratório e a execução do Windows PowerShell 5.1 com XAMPP permanecem para a máquina Windows.

Uma repetição da disputa entre excluir a sala e criar uma reserva revelou um 500 intermitente no MariaDB 10.4.32 com cache de consultas ativo. As transações da aplicação passaram a desativar esse cache apenas na própria sessão JDBC. A repetição concentrada completou **1.500 disputas e 3.000 respostas** com zero erros inesperados, duplicidades, timeouts ou deadlocks. O XAMPP pode usar sua configuração de cache existente. [Cache de consultas do MariaDB](https://mariadb.com/docs/server/ha-and-performance/optimization-and-tuning/buffers-caches-and-threads/query-cache).

Para repetir a bateria automatizada no Windows, use uma configuração separada para `ep1_reserva_salas_teste` já preparado conforme o README. Os testes limpam esse banco de teste no decorrer da execução.

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\testar.ps1 .\config\mysql-test.properties
if ($LASTEXITCODE -ne 0) { throw 'A bateria Java falhou.' }
python .\tools\testar-protocolo.py .\config\mysql-test.properties
```

O testador oficial requer Python 3, Node.js 18+ e acesso à versão fixada na primeira execução. [Preparação do banco isolado](../README.md#testes) · [Relatório de conformidade 2.11.0](RELATORIO-CONFORMIDADE-PROTOCOLO-2.11.0.md).
