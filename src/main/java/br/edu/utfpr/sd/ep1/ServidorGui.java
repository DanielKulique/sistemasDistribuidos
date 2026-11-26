package br.edu.utfpr.sd.ep1;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GraphicsEnvironment;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.concurrent.ExecutionException;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;

/** Administração local do processo e acompanhamento de sessões confirmadas pelo banco. */
final class ServidorGui extends JFrame {
    private static final long serialVersionUID = 1L;
    private final JTextField porta = new JTextField(6);
    private final JButton iniciar = new JButton("Iniciar");
    private final JButton parar = new JButton("Parar");
    private final JLabel estado = new JLabel("Servidor parado");
    private final JLabel estadoSessoes = new JLabel(" ");
    private final DefaultTableModel sessoes = new DefaultTableModel(new String[] {"Usuário", "E-mail", "Perfil"}, 0) {
        private static final long serialVersionUID = 1L;
        @Override public boolean isCellEditable(int linha, int coluna) { return false; }
    };
    private final PainelMensagens mensagens = new PainelMensagens(true);
    private final transient LogServidor log = new LogServidor(System.out, System.err, mensagens::registrar);
    private final Timer atualizacao = new Timer(1000, e -> atualizarSessoes());
    private final transient Path arquivo;
    private final transient Clock clock;
    private transient Execucao execucao;
    private boolean ocupado;
    private boolean consultando;
    private boolean fechando;

    private record Execucao(ServidorTcp tcp, UsuarioService usuarios) { }

    ServidorGui(int numeroPorta, Path arquivo, Clock clock) {
        super("Reserva de salas · Servidor EP-3");
        this.arquivo = arquivo;
        this.clock = clock;
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        porta.setName("portaServidor");
        porta.setText(Integer.toString(numeroPorta));
        iniciar.setName("iniciarServidor");
        parar.setName("pararServidor");
        estado.setName("estadoServidor");
        estadoSessoes.setName("estadoSessoes");
        iniciar.addActionListener(e -> iniciar());
        parar.addActionListener(e -> parar());

        JPanel topo = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 6));
        JLabel rotulo = new JLabel("Porta TCP");
        rotulo.setLabelFor(porta);
        for (var item : new JComponent[] {rotulo, porta, iniciar, parar, estado}) topo.add(item);

        JTable tabela = new JTable(sessoes);
        tabela.setName("usuariosLogados");
        tabela.setFillsViewportHeight(true);
        JPanel ativos = new JPanel(new BorderLayout());
        ativos.setBorder(BorderFactory.createTitledBorder("Usuários logados"));
        ativos.add(new JScrollPane(tabela));
        ativos.add(estadoSessoes, BorderLayout.SOUTH);

        JSplitPane paineis = new JSplitPane(JSplitPane.VERTICAL_SPLIT, ativos, mensagens);
        paineis.setResizeWeight(0.4);
        paineis.setContinuousLayout(true);
        add(topo, BorderLayout.NORTH);
        add(paineis);
        addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent e) {
                fechando = true;
                if (!ocupado) {
                    if (execucao == null) dispose();
                    else parar();
                }
            }
        });

        var area = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        setMinimumSize(new Dimension(Math.min(620, area.width), Math.min(460, area.height)));
        setSize(Math.min(840, area.width), Math.min(620, area.height));
        setLocationRelativeTo(null);
        controles();
    }

    private void iniciar() {
        final int numero;
        try { numero = EntradaConsole.validarPorta(porta.getText().trim()); }
        catch (IllegalArgumentException e) {
            estado.setText(e.getMessage());
            log.erro(estado.getText());
            return;
        }
        ocupado = true;
        controles();
        estado.setText("Iniciando…");
        new SwingWorker<Execucao, Void>() {
            @Override protected Execucao doInBackground() throws IOException {
                var repositorio = new RepositorioMySql(ConfiguracaoMySql.carregar(arquivo));
                var usuarios = new UsuarioService(repositorio, clock, log::erro);
                return new Execucao(new ServidorTcp(numero, usuarios, log, ServidorTcp.TIMEOUT_INATIVIDADE_MS), usuarios);
            }

            @Override protected void done() {
                ocupado = false;
                try {
                    execucao = get();
                    if (fechando) { parar(); return; }
                    Execucao ativa = execucao;
                    Thread rede = new Thread(() -> atender(ativa), "servidor-gui");
                    rede.start();
                    estado.setText("Servidor ativo na porta " + ativa.tcp.porta());
                    atualizarSessoes();
                    atualizacao.start();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    registrarFalha("Inicialização interrompida", e);
                } catch (ExecutionException e) {
                    registrarFalha("Não foi possível iniciar", e.getCause());
                }
                controles();
                if (fechando) dispose();
            }
        }.execute();
    }

    private void atender(Execucao ativa) {
        try { ativa.tcp.executar(); }
        catch (IOException e) {
            String falha = "Falha no servidor TCP — " + e.getMessage();
            log.erro(falha);
            SwingUtilities.invokeLater(() -> {
                if (execucao == ativa) {
                    estado.setText(falha);
                    parar();
                }
            });
        }
    }

    private void parar() {
        Execucao anterior = execucao;
        execucao = null;
        atualizacao.stop();
        sessoes.setRowCount(0);
        estadoSessoes.setText(" ");
        ocupado = true;
        controles();
        estado.setText("Parando…");
        new SwingWorker<Void, Void>() {
            @Override protected Void doInBackground() throws IOException {
                anterior.tcp.close();
                return null;
            }

            @Override protected void done() {
                ocupado = false;
                try {
                    get();
                    estado.setText("Servidor parado");
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    registrarFalha("Encerramento interrompido", e);
                } catch (ExecutionException e) {
                    registrarFalha("Falha ao parar", e.getCause());
                }
                controles();
                if (fechando) dispose();
            }
        }.execute();
    }

    private void atualizarSessoes() {
        Execucao atual = execucao;
        if (consultando || atual == null) return;
        consultando = true;
        new SwingWorker<List<UsuarioService.UsuarioLogado>, Void>() {
            @Override protected List<UsuarioService.UsuarioLogado> doInBackground() throws IOException {
                return atual.usuarios.usuariosLogados();
            }

            @Override protected void done() {
                consultando = false;
                if (execucao != atual) return;
                try {
                    var ativos = get();
                    sessoes.setRowCount(0);
                    for (var usuario : ativos)
                        sessoes.addRow(new Object[] {usuario.nome(), usuario.email(), usuario.perfil()});
                    estadoSessoes.setText(ativos.size() + " sessão(ões) ativa(s)");
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    log.erro("Consulta de sessões interrompida");
                    falhaSessoes();
                } catch (ExecutionException e) {
                    if (!estadoSessoes.getText().equals("Consulta de sessões indisponível"))
                        log.erro("Falha ao consultar sessões: " + e.getCause().getMessage());
                    falhaSessoes();
                }
            }
        }.execute();
    }

    private void falhaSessoes() {
        sessoes.setRowCount(0);
        estadoSessoes.setText("Consulta de sessões indisponível");
    }

    private void registrarFalha(String titulo, Throwable falha) {
        estado.setText(titulo + " — " + falha.getMessage());
        log.erro(estado.getText());
    }

    private void controles() {
        boolean parado = execucao == null;
        porta.setEnabled(parado && !ocupado);
        iniciar.setEnabled(parado && !ocupado);
        parar.setEnabled(!parado && !ocupado);
    }

    static void abrir(int porta, Path arquivo) {
        SwingUtilities.invokeLater(() -> new ServidorGui(porta, arquivo, Clock.systemUTC()).setVisible(true));
    }
}
