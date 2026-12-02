package base.controle;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import javax.annotation.PostConstruct;
import javax.faces.view.ViewScoped;
import javax.inject.Inject;
import javax.inject.Named;

import base.modelo.CampanhaEmail;
import base.modelo.CampanhaEmailDestinatario;
import base.modelo.ClienteEmailDTO;
import base.modelo.EmailDescadastrado;
import base.service.CampanhaEmailService;
import util.ExibirMensagem;
import util.UsuarioLogado;
import util.email.EnviarEmailPromocional;

/** Tela base/emailPromocional.xhtml — campanhas de e-mail promocional para clientes. */
@ViewScoped
@Named("campanhaEmailMB")
public class CampanhaEmailMB implements Serializable {

	private static final long serialVersionUID = 1L;

	@Inject
	private CampanhaEmailService service;

	private CampanhaEmail campanha;
	private List<ClienteEmailDTO> clientes = new ArrayList<>();
	private List<ClienteEmailDTO> clientesSelecionados = new ArrayList<>();
	private List<ClienteEmailDTO> clientesFiltrados;
	private String modoDestinatarios = "todos";
	private boolean incluirSecundarios = false;
	private String emailTeste;

	private List<CampanhaEmail> campanhas = new ArrayList<>();
	private long enviadosHoje;
	private CampanhaEmail campanhaDetalhe;
	private List<CampanhaEmailDestinatario> destinatariosDetalhe = new ArrayList<>();

	private List<EmailDescadastrado> descadastrados = new ArrayList<>();
	private String novoDescadastro;
	private Set<String> conjuntoDescadastrados = new HashSet<>();

	@PostConstruct
	public void inicializar() {
		novaCampanha();
		clientes = service.listarClientesComEmail();
		emailTeste = UsuarioLogado.getEmailUsuarioLogado();
		carregarCampanhas();
		carregarDescadastrados();
	}

	public void novaCampanha() {
		campanha = new CampanhaEmail();
		campanha.setAssunto("Feliz Ano Novo! Uma mensagem da DS Resíduos");
		campanha.setCorpoHtml("<p>Olá, {nome}!</p>"
				+ "<p>Neste fim de ano, toda a equipe da <strong>DS Resíduos</strong> agradece pela confiança "
				+ "e pela parceria ao longo de 2026.</p>"
				+ "<p>Desejamos a você e a toda a sua equipe um 2027 com muita saúde, paz e conquistas.</p>"
				+ "<p>Um grande abraço,<br/>Equipe DS Resíduos</p>");
		clientesSelecionados = new ArrayList<>();
		modoDestinatarios = "todos";
		incluirSecundarios = false;
	}

	public void carregarCampanhas() {
		campanhas = service.listarCampanhas();
		enviadosHoje = service.enviadosHoje();
		if (campanhaDetalhe != null) {
			for (CampanhaEmail c : campanhas) {
				if (c.equals(campanhaDetalhe)) {
					campanhaDetalhe = c;
				}
			}
		}
	}

	public void carregarDescadastrados() {
		descadastrados = service.listarDescadastrados();
		conjuntoDescadastrados = new HashSet<>();
		for (EmailDescadastrado d : descadastrados) {
			conjuntoDescadastrados.add(EnviarEmailPromocional.normalizar(d.getEmail()));
		}
	}

	// ───────────────────────── destinatários ─────────────────────────

	private List<ClienteEmailDTO> clientesDaCampanha() {
		return "todos".equals(modoDestinatarios) ? clientes : clientesSelecionados;
	}

	/** Quantos e-mails distintos realmente entrariam na fila com a escolha atual. */
	public int getQuantidadeEmailsPrevista() {
		Set<String> s = new HashSet<>();
		for (ClienteEmailDTO c : clientesDaCampanha()) {
			List<String> emails = c.getEmails();
			if (!incluirSecundarios && emails.size() > 1) {
				emails = emails.subList(0, 1);
			}
			for (String e : emails) {
				if (!conjuntoDescadastrados.contains(e)) {
					s.add(e);
				}
			}
		}
		return s.size();
	}

	public int getQuantidadeClientesEscolhidos() {
		return clientesDaCampanha().size();
	}

	public int getQuantidadeClientesSemEmail() {
		int n = 0;
		for (ClienteEmailDTO c : clientesDaCampanha()) {
			if (!c.isTemEmail()) {
				n++;
			}
		}
		return n;
	}

	public void marcarTodos() {
		clientesSelecionados = new ArrayList<>(clientesFiltrados != null ? clientesFiltrados : clientes);
	}

	public void desmarcarTodos() {
		clientesSelecionados = new ArrayList<>();
	}

	// ───────────────────────── ações ─────────────────────────

	private boolean validar() {
		String erro = "";
		if (vazio(campanha.getAssunto())) {
			erro += "Informe o assunto. ";
		}
		if (vazio(EnviarEmailPromocional.htmlParaTexto(campanha.getCorpoHtml()))) {
			erro += "Escreva a mensagem. ";
		}
		if (!vazio(campanha.getResponderPara()) && !CampanhaEmailService
				.emailValido(EnviarEmailPromocional.normalizar(campanha.getResponderPara()))) {
			erro += "O e-mail de 'Responder para' é inválido. ";
		}
		if (campanha.getIntervaloSegundos() == null || campanha.getIntervaloSegundos() < 10) {
			erro += "O intervalo entre e-mails deve ser de pelo menos 10 segundos. ";
		}
		if (campanha.getLimiteDiario() == null || campanha.getLimiteDiario() < 1) {
			erro += "Informe o limite diário. ";
		}
		if (campanha.getHoraInicio() == null || campanha.getHoraFim() == null
				|| campanha.getHoraInicio() >= campanha.getHoraFim()) {
			erro += "O horário inicial deve ser menor que o final. ";
		}
		if (!erro.isEmpty()) {
			ExibirMensagem.exibirMensagemErro(erro);
			return false;
		}
		return true;
	}

	public void enviarTeste() {
		if (!validar()) {
			return;
		}
		String destino = EnviarEmailPromocional.normalizar(emailTeste);
		if (!CampanhaEmailService.emailValido(destino)) {
			ExibirMensagem.exibirMensagemErro("Informe um e-mail válido para o teste.");
			return;
		}
		try {
			String nome = clientes.isEmpty() ? "Cliente" : clientes.get(0).getNome();
			String resposta = EnviarEmailPromocional.enviar(destino,
					"[TESTE] " + CampanhaEmailService.personalizarTexto(campanha.getAssunto(), nome),
					CampanhaEmailService.personalizar(campanha.getCorpoHtml(), nome), campanha.getResponderPara());
			ExibirMensagem.exibirMensagem("Servidor de e-mail aceitou o teste para " + destino
					+ " (resposta: " + resposta + "). Pode levar alguns minutos; confira também Spam e Promoções.");
		} catch (Exception e) {
			e.printStackTrace();
			ExibirMensagem.exibirMensagemErro("Falha ao enviar o teste: " + e.getMessage());
		}
	}

	public void iniciarCampanha() {
		if (!validar()) {
			return;
		}
		if ("selecionar".equals(modoDestinatarios) && clientesSelecionados.isEmpty()) {
			ExibirMensagem.exibirMensagemErro("Selecione pelo menos um cliente.");
			return;
		}
		if (getQuantidadeEmailsPrevista() == 0) {
			ExibirMensagem.exibirMensagemErro("Nenhum e-mail válido entre os clientes escolhidos.");
			return;
		}
		try {
			campanha.setUsuario(UsuarioLogado.getEmailUsuarioLogado());
			if (!vazio(campanha.getResponderPara())) {
				campanha.setResponderPara(EnviarEmailPromocional.normalizar(campanha.getResponderPara()));
			}
			CampanhaEmail criada = service.criarCampanha(campanha, clientesDaCampanha(), incluirSecundarios);
			ExibirMensagem.exibirMensagem("Campanha criada com " + criada.getTotalDestinatarios()
					+ " e-mails na fila. O envio acontece aos poucos, em segundo plano — pode fechar esta tela.");
			novaCampanha();
			carregarCampanhas();
		} catch (Exception e) {
			e.printStackTrace();
			ExibirMensagem.exibirMensagemErro("Erro ao criar a campanha: " + e.getMessage());
		}
	}

	public void pausar(CampanhaEmail c) {
		if (service.pausar(c.getId())) {
			ExibirMensagem.exibirMensagem("Campanha pausada.");
		}
		carregarCampanhas();
	}

	public void retomar(CampanhaEmail c) {
		if (service.retomar(c.getId())) {
			ExibirMensagem.exibirMensagem("Envio retomado.");
		}
		carregarCampanhas();
	}

	public void cancelar(CampanhaEmail c) {
		if (service.cancelar(c.getId())) {
			ExibirMensagem.exibirMensagem("Campanha cancelada. Os e-mails pendentes não serão enviados.");
		}
		carregarCampanhas();
	}

	public void reenviarErros(CampanhaEmail c) {
		int n = service.reenviarErros(c.getId());
		ExibirMensagem.exibirMensagem(n == 0 ? "Nenhum e-mail com erro para reenviar."
				: n + " e-mails com erro voltaram para a fila.");
		carregarCampanhas();
	}

	public void excluir(CampanhaEmail c) {
		if (c.isEnviando()) {
			ExibirMensagem.exibirMensagemErro("Pause ou cancele a campanha antes de excluir.");
			return;
		}
		service.excluir(c.getId());
		ExibirMensagem.exibirMensagem("Campanha removida da lista.");
		carregarCampanhas();
	}

	public void verDetalhes(CampanhaEmail c) {
		campanhaDetalhe = c;
		destinatariosDetalhe = service.listarDestinatarios(c.getId());
	}

	public void descadastrarManual() {
		String e = EnviarEmailPromocional.normalizar(novoDescadastro);
		if (!CampanhaEmailService.emailValido(e)) {
			ExibirMensagem.exibirMensagemErro("Informe um e-mail válido.");
			return;
		}
		if (service.descadastrar(e, "manual")) {
			ExibirMensagem.exibirMensagem(e + " não receberá mais e-mails promocionais.");
		} else {
			ExibirMensagem.exibirMensagem(e + " já estava descadastrado.");
		}
		novoDescadastro = null;
		carregarDescadastrados();
	}

	public void removerDescadastro(EmailDescadastrado d) {
		service.removerDescadastro(d.getId());
		ExibirMensagem.exibirMensagem(d.getEmail() + " voltará a receber e-mails promocionais.");
		carregarDescadastrados();
	}

	/** HTML final (como o cliente recebe), para a pré-visualização. */
	public String getPreviewHtml() {
		String nome = clientes.isEmpty() ? "Cliente" : clientes.get(0).getNome();
		String destino = vazio(emailTeste) ? "cliente@exemplo.com.br" : emailTeste;
		return EnviarEmailPromocional.montarHtml(CampanhaEmailService.personalizar(campanha.getCorpoHtml(), nome),
				destino);
	}

	public String getPreviewAssunto() {
		String nome = clientes.isEmpty() ? "Cliente" : clientes.get(0).getNome();
		return CampanhaEmailService.personalizarTexto(campanha.getAssunto(), nome);
	}

	private static boolean vazio(String s) {
		return s == null || s.trim().isEmpty();
	}

	// ───────────────────────── getters / setters ─────────────────────────

	public CampanhaEmail getCampanha() { return campanha; }
	public void setCampanha(CampanhaEmail campanha) { this.campanha = campanha; }
	public List<ClienteEmailDTO> getClientes() { return clientes; }
	public List<ClienteEmailDTO> getClientesSelecionados() { return clientesSelecionados; }
	public void setClientesSelecionados(List<ClienteEmailDTO> clientesSelecionados) {
		this.clientesSelecionados = clientesSelecionados == null ? new ArrayList<>() : clientesSelecionados;
	}
	public List<ClienteEmailDTO> getClientesFiltrados() { return clientesFiltrados; }
	public void setClientesFiltrados(List<ClienteEmailDTO> clientesFiltrados) { this.clientesFiltrados = clientesFiltrados; }
	public String getModoDestinatarios() { return modoDestinatarios; }
	public void setModoDestinatarios(String modoDestinatarios) { this.modoDestinatarios = modoDestinatarios; }
	public boolean isIncluirSecundarios() { return incluirSecundarios; }
	public void setIncluirSecundarios(boolean incluirSecundarios) { this.incluirSecundarios = incluirSecundarios; }
	public String getEmailTeste() { return emailTeste; }
	public void setEmailTeste(String emailTeste) { this.emailTeste = emailTeste; }
	public List<CampanhaEmail> getCampanhas() { return campanhas; }
	public long getEnviadosHoje() { return enviadosHoje; }
	public CampanhaEmail getCampanhaDetalhe() { return campanhaDetalhe; }
	public List<CampanhaEmailDestinatario> getDestinatariosDetalhe() { return destinatariosDetalhe; }
	public List<EmailDescadastrado> getDescadastrados() { return descadastrados; }
	public String getNovoDescadastro() { return novoDescadastro; }
	public void setNovoDescadastro(String novoDescadastro) { this.novoDescadastro = novoDescadastro; }
}
