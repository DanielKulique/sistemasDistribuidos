package br.edu.utfpr.sd.ep1;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.awt.BorderLayout;
import java.awt.GridLayout;
import java.awt.Dimension;
import java.awt.GraphicsEnvironment;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;

/** Formulários e resultados do contrato. A rede é executada pelo worker de ClienteGui. */
final class PainelOperacoes extends JPanel {
    private static final long serialVersionUID = 1L;
    private static final String TODAS_AS_SALAS = "Todas as salas";
    private final transient List<JComponent> controles = new ArrayList<>();
    private final JTable tabela = new JTable();
    private final JTextArea detalhes = new JTextArea(5, 40);
    private final transient List<String> operacoes;
    private final transient Map<String, JsonObject> formulariosComErro = new LinkedHashMap<>();
    private final transient Map<String, String> catalogoSalas = new LinkedHashMap<>();
    private final transient Clock clock;
    private boolean admin;

    PainelOperacoes(String grupo, Consumer<JsonObject> enviar) {
        this(grupo, enviar, Clock.systemUTC());
    }

    PainelOperacoes(String grupo, Consumer<JsonObject> enviar, Clock clock) {
        super(new BorderLayout(8, 8));
        this.clock = clock;
        operacoes = OperacoesCliente.grupo(grupo);
        JPanel acoes = new JPanel(new GridLayout(0, 3, 6, 6));
        for (String op : operacoes) {
            JButton botao = new JButton(OperacoesCliente.TITULOS.get(op)); botao.setName(op);
            botao.addActionListener(e -> {
                JsonObject req = formulario(op);
                if (req != null) enviar.accept(req);
            });
            controles.add(botao); acoes.add(botao);
        }
        add(acoes, BorderLayout.NORTH);
        tabela.setName(grupo + "Tabela"); tabela.setAutoCreateRowSorter(true);
        add(new JScrollPane(tabela), BorderLayout.CENTER);
        detalhes.setEditable(false); detalhes.setLineWrap(true); detalhes.setWrapStyleWord(true);
        if (GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds().height < 600)
            detalhes.setRows(2);
        detalhes.setName(grupo + "Detalhes");
        add(new JScrollPane(detalhes), BorderLayout.SOUTH);
    }


    void permissoes(boolean admin, boolean ocupado) {
        this.admin = admin;
        for (JComponent botao : controles) {
            boolean exigeAdmin = "admin".equals(Protocolo.string(
                    Contrato.DOCUMENTO.getAsJsonObject("access"), botao.getName()));
            botao.setEnabled(!ocupado && (!exigeAdmin || admin));
        }
    }

    void limpar() {
        tabela.setModel(new DefaultTableModel());
        detalhes.setText("");
        formulariosComErro.clear();
        catalogoSalas.clear();
    }

    private JsonObject formulario(String op) {
        JsonObject req = new JsonObject(); req.addProperty("op", op);
        if (OperacoesCliente.campos(op).isEmpty()) return req;
        JPanel campos = new JPanel();
        campos.setLayout(new BoxLayout(campos, BoxLayout.Y_AXIS));
        Map<String, JComponent> valores = new LinkedHashMap<>();
        List<JCheckBox> horarios = new ArrayList<>();
        JsonObject anterior = formulariosComErro.getOrDefault(op, new JsonObject());
        for (String campo : OperacoesCliente.campos(op)) {
            if (campo.equals("slots")) {
                campos.add(new JLabel("Funcionamento: marque os horários. Na atualização, vazio mantém a grade."));
                JPanel grade = new JPanel(new GridLayout(0, 7, 2, 2));
                grade.add(new JLabel("Aula"));
                for (String dia : new String[] {"Seg", "Ter", "Qua", "Qui", "Sex", "Sáb"}) grade.add(new JLabel(dia));
                var aulas = Contrato.DOCUMENTO.getAsJsonObject("schemas").getAsJsonObject("slot").getAsJsonObject("x-horarios");
                for (var aula : aulas.entrySet()) {
                    grade.add(new JLabel(aula.getKey() + " " + aula.getValue().getAsJsonArray().get(0).getAsString()));
                    for (int dia = 2; dia <= 7; dia++) {
                        JCheckBox opcao = new JCheckBox(); opcao.setName(dia + aula.getKey());
                        if (anterior.has("slots"))
                            opcao.setSelected(anterior.getAsJsonArray("slots").contains(new com.google.gson.JsonPrimitive(opcao.getName())));
                        opcao.setToolTipText(dia + aula.getKey()); horarios.add(opcao); grade.add(opcao);
                    }
                }
                campos.add(grade);
            } else {
                String inicial = Protocolo.string(anterior, campo);
                if (campo.equals("resources") && anterior.has(campo))
                    inicial = String.join(", ", SalaService.lista(anterior.getAsJsonArray(campo)));
                boolean destino = op.equals("update_reservation") && campo.equals("room_id");
                boolean consulta = op.equals("read_room") && campo.equals("room_id");
                if (inicial == null && !destino && !consulta
                        && List.of("room_id", "reservation_id", "target_user").contains(campo))
                    inicial = selecionado(campo.equals("target_user") ? "user" : campo);
                campos.add(new JLabel((destino ? "Sala de destino" : OperacoesCliente.rotulo(campo))
                        + (OperacoesCliente.obrigatorio(op, campo) ? "" : " (opcional)")));
                JComponent entrada = entrada(op, campo, inicial);
                entrada.setMaximumSize(new Dimension(Integer.MAX_VALUE, 30));
                entrada.setName(campo); valores.put(campo, entrada); campos.add(entrada);
                if (op.equals("update_room") && campo.equals("resources"))
                    campos.add(new JLabel("Vazio mantém os recursos. Digite 0 para remover todos."));
                if (op.equals("update_reservation") && campo.equals("reservation_id"))
                    campos.add(new JLabel("Altere o intervalo para liberar parte do horário."));
            }
        }
        JScrollPane rolagem = new JScrollPane(campos);
        var area = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        int largura = op.contains("room") ? 720 : 500;
        rolagem.setPreferredSize(new Dimension(Math.min(largura, area.width - 100), Math.min(500, area.height - 120)));
        if (JOptionPane.showConfirmDialog(this, rolagem, OperacoesCliente.TITULOS.get(op),
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return null;
        valores.forEach((campo, entrada) -> OperacoesCliente.preencher(req, campo, texto(entrada)));
        if (OperacoesCliente.campos(op).contains("slots")) {
            JsonArray slots = new JsonArray(); horarios.stream().filter(JCheckBox::isSelected).forEach(c -> slots.add(c.getName()));
            req.add("slots", slots);
        }
        if ((op.startsWith("delete_") || op.equals("admin_delete_user")) && JOptionPane.showConfirmDialog(this,
                op.equals("delete_reservation") ? "Cancelar a reserva e liberar seus horários?" : "Confirmar a exclusão?",
                "Confirmação", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return null;
        return req;
    }

    private String selecionado(String campo) {
        int linha = tabela.getSelectedRow();
        if (linha < 0) return null;
        for (int i = 0; i < tabela.getColumnCount(); i++)
            if (tabela.getColumnName(i).equals(OperacoesCliente.rotulo(campo)))
                return tabela.getValueAt(linha, i).toString();
        return null;
    }

    private JComponent entrada(String op, String campo, String inicial) {
        if (campo.equals("password")) return new JPasswordField(28);
        boolean consulta = op.equals("read_room");
        if (campo.equals("room_id") && (consulta || (op.equals("update_reservation") && !catalogoSalas.isEmpty()))) {
            JComboBox<String> opcoes = new JComboBox<>();
            opcoes.setEditable(true);
            String padrao = consulta ? TODAS_AS_SALAS : "";
            opcoes.addItem(padrao);
            catalogoSalas.forEach((id, nome) -> opcoes.addItem(id + " — " + nome));
            opcoes.setSelectedItem(inicial == null ? padrao : inicial);
            return opcoes;
        }
        if (List.of("start_time", "end_time", "role", "scope", "room_status").contains(campo)) {
            var esquema = Contrato.DOCUMENTO.getAsJsonObject("schemas").getAsJsonObject(campo);
            JComboBox<String> opcoes = new JComboBox<>();
            if (op.startsWith("update_") || op.equals("admin_update_user") || !OperacoesCliente.obrigatorio(op, campo))
                opcoes.addItem("");
            for (String valor : SalaService.lista(esquema.getAsJsonArray("enum"))) {
                if (admin || !campo.equals("scope") || !valor.equals("all")) opcoes.addItem(valor);
            }
            if (inicial != null) opcoes.setSelectedItem(inicial);
            return opcoes;
        }
        return new JTextField(inicial, 28);
    }

    private static String texto(JComponent entrada) {
        if (entrada instanceof JComboBox<?> combo) {
            Object valor = combo.isEditable() ? combo.getEditor().getItem() : combo.getSelectedItem();
            String texto = valor == null ? "" : valor.toString();
            if (combo.isEditable() && TODAS_AS_SALAS.equals(texto)) return "";
            int separador = combo.isEditable() ? texto.indexOf(" — ") : -1;
            return separador < 0 ? texto : texto.substring(0, separador);
        }
        if (entrada instanceof JPasswordField senha) {
            char[] valor = senha.getPassword();
            try { return new String(valor); }
            finally { java.util.Arrays.fill(valor, '\0'); senha.setText(""); }
        }
        return ((JTextField) entrada).getText();
    }

    void mostrar(JsonObject req, JsonObject res) {
        String op = Protocolo.string(req, "op");
        if (!operacoes.contains(op)) return;
        detalhes.setText(Protocolo.string(res, "status") + " — " + Protocolo.string(res, "message"));
        if (!"200".equals(Protocolo.string(res, "status")) && !"201".equals(Protocolo.string(res, "status"))) {
            if (!"401".equals(Protocolo.string(res, "status"))) {
                JsonObject dados = req.deepCopy();
                dados.remove("token");
                dados.remove("password");
                formulariosComErro.put(op, dados);
            }
            if ("409".equals(Protocolo.string(res, "status")) && OperacoesCliente.consultaAposErro(req, res) != null)
                detalhes.append("\nVeja as alternativas em Salas e agenda. O formulário foi preservado.");
            return;
        }
        formulariosComErro.remove(op);
        mostrarResultado(req, res, false);
    }

    void atualizarCatalogo(JsonObject req, JsonObject res) {
        if (!"200".equals(Protocolo.string(res, "status"))) return;
        String op = Protocolo.string(req, "op");
        if (op.equals("list_rooms") || (op.equals("read_room") && res.has("rooms"))) {
            if (op.equals("read_room") || (!req.has("date") && !req.has("min_capacity"))) catalogoSalas.clear();
            for (var item : res.getAsJsonArray("rooms")) guardarSala(item.getAsJsonObject());
        } else if (op.equals("read_room")) guardarSala(res);
        else if (op.equals("delete_room")) catalogoSalas.remove(Protocolo.string(req, "room_id"));
    }

    private void guardarSala(JsonObject sala) {
        catalogoSalas.put(Protocolo.string(sala, "room_id"), Protocolo.string(sala, "name"));
    }

    void mostrarResultado(JsonObject req, JsonObject res, boolean preservarDetalhes) {
        String op = Protocolo.string(req, "op");
        if (!operacoes.contains(op)) return;
        var agora = LocalDateTime.now(clock.withZone(SalaService.FUSO));
        boolean faixaIniciada = (op.equals("list_rooms") || op.equals("check_availability"))
                && agora.toLocalDate().toString().equals(Protocolo.string(req, "date"))
                && Contrato.campo("start_time", req.get("start_time"))
                && !LocalTime.parse(Protocolo.string(req, "start_time")).isAfter(agora.toLocalTime());
        if (faixaIniciada) {
            res = res.deepCopy();
            res.remove("available");
            if (res.has("rooms"))
                res.getAsJsonArray("rooms").forEach(sala -> sala.getAsJsonObject().remove("available"));
        }
        JsonArray linhas = null;
        for (String lista : new String[] {"users", "rooms", "reservations", "agenda"}) if (res.has(lista)) linhas = res.getAsJsonArray(lista);
        boolean hoje = agora.toLocalDate().toString().equals(Protocolo.string(res, "date"));
        if (res.has("agenda")) linhas = horariosExibidos(res, hoje, agora.toLocalTime());
        if (op.equals("read_room") && res.has("rooms") && res.has("date")) {
            linhas = new JsonArray();
            for (var item : res.getAsJsonArray("rooms")) {
                var sala = item.getAsJsonObject();
                var horarios = horariosExibidos(sala, hoje, agora.toLocalTime());
                if (horarios.isEmpty()) linhas.add(sala);
                for (var horario : horarios) {
                    var linha = new JsonObject();
                    for (String campo : List.of("room_id", "name", "room_status")) linha.add(campo, sala.get(campo));
                    horario.getAsJsonObject().entrySet().forEach(campo -> linha.add(campo.getKey(), campo.getValue()));
                    linhas.add(linha);
                }
            }
        }
        StringBuilder texto = new StringBuilder(detalhes.getText());
        for (var campo : res.entrySet()) if (!List.of("op", "status", "message").contains(campo.getKey())
                && Contrato.DOCUMENTO.getAsJsonObject("schemas").has(campo.getKey()) && campo.getValue().isJsonPrimitive())
            texto.append("\n").append(OperacoesCliente.rotulo(campo.getKey())).append(": ").append(campo.getValue().getAsString());
        if (faixaIniciada) texto.append("\nA faixa de hoje já começou. Informe um horário futuro para reservar.");
        if (!preservarDetalhes) detalhes.setText(texto.toString());
        if (linhas == null) { linhas = new JsonArray(); JsonObject dado = res.deepCopy();
            dado.remove("op"); dado.remove("status"); dado.remove("message"); linhas.add(dado); }
        var colunas = new java.util.LinkedHashSet<String>();
        linhas.forEach(l -> colunas.addAll(l.getAsJsonObject().keySet()));
        colunas.removeIf(c -> !c.equals("slot_status") && !Contrato.DOCUMENTO.getAsJsonObject("schemas").has(c));
        List<String> chaves = new ArrayList<>(colunas);
        DefaultTableModel modelo = new DefaultTableModel(chaves.stream().map(OperacoesCliente::rotulo).toArray(), 0) {
            private static final long serialVersionUID = 1L;
            @Override public boolean isCellEditable(int linha, int coluna) { return false; }
        };
        for (var linha : linhas) modelo.addRow(chaves.stream().map(c -> {
            var valor = linha.getAsJsonObject().get(c);
            if (valor == null) return "";
            if (valor.isJsonArray() && java.util.stream.StreamSupport.stream(valor.getAsJsonArray().spliterator(), false)
                    .allMatch(v -> v.isJsonPrimitive() && v.getAsJsonPrimitive().isString()))
                return String.join(", ", SalaService.lista(valor.getAsJsonArray()));
            return valor.isJsonPrimitive() ? valor.getAsString() : "";
        }).toArray());
        tabela.setModel(modelo);
    }

    private static JsonArray horariosExibidos(JsonObject sala, boolean hoje, LocalTime agora) {
        var agenda = sala.getAsJsonArray("agenda");
        if (!hoje) return agenda;
        var exibidos = new JsonArray();
        for (var item : agenda) {
            var horario = item.getAsJsonObject();
            if (!"livre".equals(Protocolo.string(horario, "slot_status"))
                    || LocalTime.parse(Protocolo.string(horario, "start_time")).isAfter(agora))
                exibidos.add(horario);
        }
        return exibidos;
    }
}
