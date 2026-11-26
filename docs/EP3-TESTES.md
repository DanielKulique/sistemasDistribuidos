# EP-3 · Testes executados na versão 2.9.2

Registro histórico de 25/11/2026. Os resultados vigentes estão no [relatório final de conformidade 2.10.0](RELATORIO-CONFORMIDADE-PROTOCOLO-2.10.0-FINAL.md).

## Ambiente e resultados

Bateria executada em 25/11/2026, com compilação para Java 17 e execução no OpenJDK 17.0.21.1 em Linux com sessão gráfica. Foram usados MySQL 8.0.46 e MariaDB 10.4.34, cada um com seu próprio `ep1_reserva_salas_teste`. A bateria Java foi reaplicada com Ant no banco MySQL isolado.

| Bateria | MySQL 8.0.46 | MariaDB 10.4.34 |
|---|---:|---:|
| `TesteArquivo` · persistência legada | 11 verificações | 11 verificações |
| `TesteEp1` · conta, sessão, console e regressão | 218 verificações | 218 verificações |
| `TesteComunicacao` · TCP, framing e contrato | 43 casos, 545 verificações | 43 casos, 545 verificações |
| `TesteEp2` · administração, salas, slots, JDBC e rollback | 197 verificações | 197 verificações |
| `TesteEp3` · reservas, erros, persistência e falha SQL por TCP | 99 verificações | 99 verificações |
| `TesteConcorrenciaEp3` · clientes TCP em disputa | 253 disputas, 1.149 verificações | 253 disputas, 1.144 verificações |
| `TesteGui` · regressão de conta Swing | 45 verificações | 45 verificações |
| `TesteAplicacao` · entrada integrada do NetBeans | Aprovada | Aprovada |
| `TesteGuiEp2` · administração e salas Swing | 22 verificações | 22 verificações |
| `TesteGuiEp3` · dois clientes e servidor Swing com JDBC | 61 verificações | 61 verificações |
| Testador oficial do AsyncAPI 2.9.2 | 102 aprovados de 102 | 102 aprovados de 102 |

Cada execução completa teve 10 baterias Java aprovadas, 102 casos oficiais aprovados, 0 reprovações e 0 bloqueios. Os 43 casos TCP e as verificações de cada classe estão incluídos nas baterias Java. As contagens de verificações variam na concorrência conforme as operações de limpeza necessárias após cada desfecho.

## Concorrência

A e B usam contas distintas e conexões TCP reais, com duas threads prontas antes de uma barreira liberar os pedidos. Em E, o segundo processo Java escuta em outra porta e compartilha exclusivamente o banco de testes. Cada rodada confere os códigos e o estado persistido antes da limpeza.

| Cenário | Rodadas por banco | Resultado verificado |
|---|---:|---|
| A · intervalos idênticos | 50 | Uma criação 201 e um conflito 409 |
| B · sobreposição parcial | 50 | Uma criação 201 e um conflito 409 |
| C · intervalos adjacentes | 50 | Duas criações 201 e dois registros sem sobreposição |
| D · ampliação de reserva contra criação | 50 | Apenas uma operação vence. A ampliação rejeitada preserva o registro original inteiro. |
| E · criação idêntica em JVMs diferentes | 50 | Uma criação 201, um conflito 409 e apenas uma reserva |
| Disputas complementares | 5 | Liberação parcial, cancelamento duplo, duas atualizações, inativação da sala e remoção da sala |

| Indicador | MySQL | MariaDB |
|---|---:|---:|
| Pedidos concorrentes e respostas recebidas | 510 de 510 | 510 de 510 |
| Sucessos 200/201 | 307 | 307 |
| 409 e 404 previstos nas disputas | 203 | 203 |
| Erros inesperados, pares sobrepostos, timeouts e deadlocks | 0 em cada métrica | 0 em cada métrica |

## Persistência e protocolo

- O teste de EP-2 verificou rollback por restrição SQL, integridade referencial e leitura em outra JVM. O teste de EP-3 provocou uma restrição JDBC enquanto o TCP processava uma alteração e comparou o estado antes e depois. O 500 correspondeu ao contrato, as escritas na sessão e na reserva foram revertidas e a mesma conexão aceitou a leitura seguinte.
- O schema atual foi exercitado em banco limpo. A migração da EP-2 recebeu duas aplicações em cada motor. Em MySQL, um dump somente de dados antes e depois foi idêntico, incluindo reserva, sessão, sala e recurso legados. Em MariaDB, foram verificadas a preservação da sala e do recurso legado e a criação do índice.
- Os testes TCP do projeto cobrem fragmentação, listas de linhas na mesma conexão, JSON e Unicode, limite de 8192 bytes no pedido, respostas maiores, falhas de transporte e reconexão. O testador oficial verificou formatos, mensagens, operações e erros na versão publicada.

## Validação gráfica

Foram abertas duas janelas cliente e uma janela servidor com rede e banco reais. O teste dirigiu conexão e desconexão, validação de porta, cadastro, login, logout, autorização visual, agenda, formulários de reserva, tabelas, cancelamento e tráfego enviado/recebido. Um lock JDBC foi mantido enquanto o cliente aguardava a rede, e a EDT continuou processando eventos. A lista de sessões acompanhou login, logout, fechamento de socket, promoção, renomeação, exclusão por outra instância, reinício e expiração sem interação. As capturas geradas ficam em `build/gui-ep3-cliente.png` e `build/gui-ep3-servidor.png`.

A execução gráfica ocorreu em Linux. O painel de controle do XAMPP, a interface da IDE NetBeans, os launchers PowerShell em Windows e projetos de outros grupos ficaram fora desta execução. O alvo Ant utilizado pelo NetBeans e o motor MariaDB 10.4 foram exercitados. Uma verificação extra confirmou a abertura da janela pelo launcher `./servidor.sh --gui`.

## Reprodução

Prepare o schema e a configuração do banco **exclusivo** de testes conforme o [README](../README.md). Execute um comando por vez no mesmo banco.

```bash
./testar.sh --oficial config/mysql-test.properties
./testar.sh --sem-gui config/mysql-test.properties
./testar.sh --sem-banco --sem-gui
ant -Dmysql.test.config=config/mysql-test.properties clean jar test
```

Para rodar só a EP-3 com banco, use `ant -Dmysql.test.config=config/mysql-test.properties test-ep3-db`. Para rodar só o testador oficial após compilar, use `python3 tools/testar-protocolo.py config/mysql-test.properties`.

Para repetir o teste de migração, aplique o `sql/schema.sql` da revisão EP-2 a uma instância de teste separada. Crie registros de amostra com a aplicação anterior, capture um dump apenas dos dados, execute `sql/migrations/003-ep3.sql` duas vezes no banco selecionado e compare um novo dump. Confirme o índice com `SHOW INDEX FROM sessoes WHERE Key_name = 'idx_sessoes_ultimo_uso';`.

Os logs desta validação foram gravados em `build/ep3-mysql-final.log`, `build/ep3-mariadb-final.log` e `build/ep3-ant-final.log`. A execução adicional em modo headless completou as três baterias sem banco, inclusive os 43 casos TCP. Os registros do modo headless e do launcher ficam em `build/ep3-headless.log` e `build/ep3-launcher-gui.log`. A demonstração com dois clientes está no [roteiro de avaliação](EP3-ROTEIRO-AVALIACAO.md).
