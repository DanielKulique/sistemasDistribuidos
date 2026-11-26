# EP-3 · Roteiro para avaliação

## Preparação

Use JDK 17 ou superior e um banco MySQL/MariaDB com o schema aplicado e o arquivo `config/mysql.properties` preenchido. No XAMPP, inicie o módulo **MySQL** no painel de controle. Para um banco já existente, pare todas as instâncias e aplique `sql/migrations/003-ep3.sql` e `sql/migrations/004-protocolo-2.10.0.sql` conforme o README. Os comandos de preparação e a configuração de acesso estão no [README](../README.md).

Antes da apresentação, execute a carga da avaliação para preparar os seis laboratórios e as 33 contas comuns. Em Linux, rode `./build.sh --classes-only` e depois `java -cp 'build/classes:lib/*' br.edu.utfpr.sd.ep1.DadosAvaliacao config/mysql.properties`. No Windows, compile com `build.ps1 -SomenteClasses` e use `'build/classes;lib/*'` no classpath dessa mesma classe. [Comandos completos](../README.md#dados-de-demonstração-para-a-avaliação).

Abra um terminal para o servidor e outros dois para os clientes. No primeiro terminal, inicie a interface do servidor com o comando abaixo.

```bash
./servidor.sh --gui 5000 config/mysql.properties
```

Clique em **Iniciar**. Use o comando abaixo em cada terminal de cliente.

```bash
./cliente.sh 127.0.0.1 5000
```

No Windows, use `servidor.ps1 --gui 26000 config/mysql.properties` e `cliente.ps1 127.0.0.1 26000` conforme os comandos do README para PowerShell. Em outra máquina, substitua `127.0.0.1` pelo IP da máquina do servidor. O [README](../README.md) também lista os alvos para NetBeans e Ant.

## Demonstrar a consulta coletiva da versão 2.11.0

1. Entre com `demolabaa@ep3.example.com` na primeira janela e `demolabab@ep3.example.com` na segunda. Ambas usam `DemoEP3211`.
2. Abra **Salas e agenda → Consultar salas e agendas**. Confirme **Todas as salas** com a data em branco. Mostre os seis laboratórios e seus números. Selecione o **Laboratorio 01** pelo número e confirme com a data ainda em branco.
3. Consulte o mesmo laboratório com a data da próxima segunda-feira futura. Repita mantendo **Todas as salas** na mesma data. Mostre os 17 horários de cada laboratório e a resposta completa na aba de mensagens. Consulte um domingo para mostrar as agendas vazias.
4. Reserve **07:30–08:20** no **Laboratorio 01** para a segunda-feira escolhida. Repita a consulta coletiva nas duas janelas. Ambas mostram quem reservou. A primeira mostra também o número da reserva. Entre como administrador em outra janela para mostrar a mesma identificação.
5. Cancele a reserva após a demonstração e faça logout.

## Criar salas para a demonstração complementar

1. No cliente A, clique em **Conectar** e entre como `admin@admin.com` com senha `admin` em um banco novo. Mostre a sessão na tabela da GUI do servidor.
2. Em **Salas e agenda**, clique em **Cadastrar sala**. Use `Sala Demo EP3`, capacidade `8`, localização `Bloco A`, recurso `Quadro`, e marque segunda-feira nas aulas `2M1`, `2M2` e `2M3`. Anote o número devolvido. Crie uma segunda sala ativa com capacidade suficiente, com `2M1` e `3M1`. Anote o número dela também.
3. Saia da sessão admin. Cadastre e entre com duas contas comuns nos clientes A e B, por exemplo `demoum` e `demodois`, com e-mails distintos e senha alfanumérica. Mostre os dois perfis `user` na tabela do servidor.
4. Use a data da **próxima segunda-feira futura**. Em A, consulte a sala e agenda do dia pelo ID e data. Mostre os três horários livres.

## Reservar, consultar e liberar

1. Em A, use **Reservar sala** com o ID, a data, 07:30–09:10, tópico `Projeto` e 4 participantes. A criação devolve 201 e o número da reserva.
2. Use **Listar reservas** e **Consultar reserva** pelo número recebido. Em B, consulte a mesma sala com data e mostre os horários ocupados. Tente ler o ID da reserva de A e mostre 403.
3. Em A, use **Atualizar reserva**. Informe o ID, novo fim 08:20, tópico `Revisao do projeto` e 3 participantes. Consulte a disponibilidade em B para 08:20–09:10 e mostre `true`.
4. Em A, liste as salas para carregar as opções do formulário. Atualize a mesma reserva escolhendo a segunda sala e a terça-feira seguinte. Confirme o mesmo ID com a nova sala e data e verifique em B que 07:30–08:20 foi liberado na origem.
5. Em A, clique em **Cancelar reserva e liberar sala**, informe o ID e confirme. Em B, confirme que 07:30–08:20 ficou livre também no destino.
6. Nas duas interfaces, mostre as abas de mensagens enviadas e recebidas. No servidor, mostre a lista de usuários e os eventos. Para demonstrar sessão persistente, desconecte apenas o TCP em B, confira que a sessão permanece na lista, reconecte e consulte o cadastro. Depois, faça logout e confira a remoção da lista.

## Disputar a mesma faixa

1. Deixe A e B no formulário de criação, ambos com o mesmo ID de sala, data e faixa 08:20–09:10. Preencha o assunto e use 4 participantes em ambos.
2. Confirme os dois formulários juntos. Uma janela recebe 201 e a outra recebe 409 **Sala ja reservada no periodo solicitado**. Mostre pelo servidor os dois pedidos e os dois resultados.
3. Consulte a agenda para confirmar a ocupação. Liste as reservas em cada cliente para mostrar que apenas o vencedor tem o novo ID.
4. A prova repetível usa duas threads com barreira de largada e testa também duas JVMs compartilhando o banco. Execute o comando abaixo em um banco exclusivo de testes já preparado.

```bash
ant -Dmysql.test.config=config/mysql-test.properties test-ep3-db
```

Sem Ant, use `./testar.sh --sem-gui config/mysql-test.properties`. Os dois comandos executam 50 rodadas por cenário, incluindo trocas opostas, criação concorrente com transferência e atualização do mesmo ID em duas JVMs.

## Encerrar

Cancele a reserva de demonstração, encerre as sessões e clique em **Parar** na interface do servidor. Use uma faixa futura na próxima apresentação para repetir o fluxo com os mesmos horários.
