package br.edu.utfpr.sd.ep1;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.awt.BorderLayout;
import java.awt.GridLayout;
import java.awt.Dimension;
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
    private final transient List<JComponent> controles = new ArrayList<>();
    private final JTable tabela = new JTable();
    private final JTextArea detalhes = new JTextArea(5, 40);
    private final transient List<String> operacoes;
    private final transient Map<String, JsonObject> formulariosComErro = new LinkedHashMap<>();
    private boolean admin;

    PainelOperacoes(String grupo, Consumer<JsonObject> enviar) {
        super(new BorderLayout(8, 8));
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
                if (inicial == null && List.of("room_id", "reservation_id", "target_user").contains(campo))
                    inicial = selecionado(campo.equals("target_user") ? "user" : campo);
                campos.add(new JLabel(OperacoesCliente.rotulo(campo)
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
        rolagem.setPreferredSize(new Dimension(op.contains("room") ? 720 : 500, 500));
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
        if (entrada instanceof JComboBox<?> combo) return (String) combo.getSelectedItem();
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
            return;
        }
        formulariosComErro.remove(op);
        JsonArray linhas = null;
        for (String lista : new String[] {"users", "rooms", "reservations", "agenda"}) if (res.has(lista)) linhas = res.getAsJsonArray(lista);
        StringBuilder texto = new StringBuilder(detalhes.getText());
        for (var campo : res.entrySet()) if (!List.of("op", "status", "message").contains(campo.getKey())
                && Contrato.DOCUMENTO.getAsJsonObject("schemas").has(campo.getKey()) && campo.getValue().isJsonPrimitive())
            texto.append("\n").append(OperacoesCliente.rotulo(campo.getKey())).append(": ").append(campo.getValue().getAsString());
        detalhes.setText(texto.toString());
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
}
