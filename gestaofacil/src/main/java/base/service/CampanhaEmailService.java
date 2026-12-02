package base.service;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import javax.inject.Inject;
import javax.mail.internet.InternetAddress;
import javax.persistence.EntityManager;

import base.modelo.CampanhaEmail;
import base.modelo.CampanhaEmailDestinatario;
import base.modelo.ClienteEmailDTO;
import base.modelo.EmailDescadastrado;
import util.Transacional;
import util.email.EnviarEmailPromocional;

/**
 * Campanhas de e-mail promocional: monta a fila de destinatários e envia um
 * e-mail por vez, chamado periodicamente pelo agendador em background
 * (util.CampanhaEmailSchedulerListener -> /rest/emailPromocional/processar).
 *
 * Cuidados contra spam/bloqueio do provedor:
 * - intervalo entre envios com variação aleatória (+-30%), nada de rajada;
 * - limite diário somando todas as campanhas;
 * - só envia na janela de horário comercial (e, por padrão, não no fim de semana);
 * - e-mails repetidos entre clientes recebem uma única vez;
 * - quem se descadastrou nunca recebe;
 * - falhas seguidas do servidor SMTP (limite atingido, fora do ar...) fazem
 *   o envio esperar cada vez mais e, na 5ª seguida, pausam a campanha.
 *
 * As mudanças de situação/contadores são feitas com UPDATE pontual (e não
 * merge da entidade inteira) para o agendador não sobrescrever uma pausa ou
 * cancelamento feito na tela ao mesmo tempo.
 */
public class CampanhaEmailService implements Serializable {

	private static final long serialVersionUID = 1L;

	private static final int MAX_ERROS_CONSECUTIVOS = 5;
	private static final Random RANDOM = new Random();

	@Inject
	private EntityManager manager;

	// ───────────────────────── clientes / destinatários ─────────────────────────

	/** Clientes ativos com seus e-mails válidos (principal, 2 e 3). */
	@SuppressWarnings("unchecked")
	public List<ClienteEmailDTO> listarClientesComEmail() {
		List<Object[]> linhas = manager.createQuery("select c.id, c.nomeRazaoSocial, c.nomeFantasia, c.email, "
				+ "c.email2, c.email3 from Cliente c where c.status = true order by c.nomeRazaoSocial")
				.getResultList();
		Set<String> descadastrados = emailsDescadastrados();
		List<ClienteEmailDTO> lista = new ArrayList<>();
		for (Object[] l : linhas) {
			String nome = l[1] != null ? (String) l[1] : (String) l[2];
			ClienteEmailDTO dto = new ClienteEmailDTO((Long) l[0], nome);
			Set<String> emails = new LinkedHashSet<>();
			for (int i = 3; i <= 5; i++) {
				emails.addAll(extrairEmails((String) l[i]));
			}
			int desc = 0;
			for (String e : emails) {
				if (descadastrados.contains(e)) {
					desc++;
				}
			}
			dto.getEmails().addAll(emails);
			dto.setDescadastrados(desc);
			lista.add(dto);
		}
		return lista;
	}

	/** Um campo pode ter mais de um e-mail ("a@x.com; b@y.com"): separa e valida cada um. */
	public static List<String> extrairEmails(String campo) {
		List<String> lista = new ArrayList<>();
		if (campo == null) {
			return lista;
		}
		for (String parte : campo.split("[;,\\s]+")) {
			String e = EnviarEmailPromocional.normalizar(parte);
			if (emailValido(e)) {
				lista.add(e);
			}
		}
		return lista;
	}

	public static boolean emailValido(String e) {
		if (e == null || e.length() < 6 || !e.matches("^[a-z0-9._%+'-]+@[a-z0-9.-]+\\.[a-z]{2,}$")) {
			return false;
		}
		try {
			new InternetAddress(e, true).validate();
			return true;
		} catch (Exception ex) {
			return false;
		}
	}

	// ───────────────────────── campanhas ─────────────────────────

	/**
	 * Cria a campanha já em envio, com um destinatário por e-mail distinto.
	 *
	 * @return a campanha criada (totalDestinatarios = e-mails que entraram na fila)
	 */
	@Transacional
	public CampanhaEmail criarCampanha(CampanhaEmail c, List<ClienteEmailDTO> clientes, boolean incluirSecundarios) {
		Set<String> descadastrados = emailsDescadastrados();
		Set<String> jaIncluidos = new HashSet<>();
		List<CampanhaEmailDestinatario> fila = new ArrayList<>();
		for (ClienteEmailDTO cli : clientes) {
			List<String> emails = cli.getEmails();
			if (!incluirSecundarios && emails.size() > 1) {
				emails = emails.subList(0, 1);
			}
			for (String e : emails) {
				if (descadastrados.contains(e) || !jaIncluidos.add(e)) {
					continue;
				}
				CampanhaEmailDestinatario d = new CampanhaEmailDestinatario();
				d.setClienteId(cli.getId());
				d.setNome(cli.getNome());
				d.setEmail(e);
				fila.add(d);
			}
		}
		c.setSituacao(CampanhaEmail.ENVIANDO);
		c.setDataCriacao(new Date());
		c.setProximoEnvio(new Date());
		c.setTotalDestinatarios(fila.size());
		manager.persist(c);
		int i = 0;
		for (CampanhaEmailDestinatario d : fila) {
			d.setCampanha(c);
			manager.persist(d);
			if (++i % 200 == 0) {
				manager.flush();
			}
		}
		return c;
	}

	@SuppressWarnings("unchecked")
	public List<CampanhaEmail> listarCampanhas() {
		return manager.createQuery("from CampanhaEmail where status = true order by id desc").setMaxResults(50)
				.getResultList();
	}

	@SuppressWarnings("unchecked")
	public List<CampanhaEmailDestinatario> listarDestinatarios(Long campanhaId) {
		List<CampanhaEmailDestinatario> l = manager
				.createQuery("from CampanhaEmailDestinatario d where d.campanha.id = :id order by d.id")
				.setParameter("id", campanhaId).getResultList();
		// Erros primeiro, depois enviados/ignorados (mais recentes antes), pendentes por último.
		List<CampanhaEmailDestinatario> ordenada = new ArrayList<>(l);
		ordenada.sort((a, b) -> {
			int c = ordem(a.getSituacao()) - ordem(b.getSituacao());
			if (c != 0) {
				return c;
			}
			if (a.getDataEnvio() != null && b.getDataEnvio() != null) {
				return b.getDataEnvio().compareTo(a.getDataEnvio());
			}
			return a.getId().compareTo(b.getId());
		});
		return ordenada;
	}

	private static int ordem(String situacao) {
		if (CampanhaEmailDestinatario.ERRO.equals(situacao)) {
			return 0;
		}
		if (CampanhaEmailDestinatario.PENDENTE.equals(situacao)) {
			return 2;
		}
		return 1;
	}

	@Transacional
	public boolean pausar(Long id) {
		return manager.createQuery("update CampanhaEmail set situacao = :p, motivoPausa = :m "
				+ "where id = :id and situacao = :e").setParameter("p", CampanhaEmail.PAUSADA)
				.setParameter("m", "Pausada manualmente").setParameter("id", id)
				.setParameter("e", CampanhaEmail.ENVIANDO).executeUpdate() > 0;
	}

	@Transacional
	public boolean retomar(Long id) {
		return manager.createQuery("update CampanhaEmail set situacao = :e, motivoPausa = null, "
				+ "errosConsecutivos = 0, proximoEnvio = :agora where id = :id and situacao = :p")
				.setParameter("e", CampanhaEmail.ENVIANDO).setParameter("agora", new Date())
				.setParameter("id", id).setParameter("p", CampanhaEmail.PAUSADA).executeUpdate() > 0;
	}

	/** Cancela: os e-mails ainda pendentes viram IGNORADO e nunca serão enviados. */
	@Transacional
	public boolean cancelar(Long id) {
		int n = manager.createQuery("update CampanhaEmail set situacao = :c, dataConclusao = :agora "
				+ "where id = :id and situacao in (:e, :p)").setParameter("c", CampanhaEmail.CANCELADA)
				.setParameter("agora", new Date()).setParameter("id", id)
				.setParameter("e", CampanhaEmail.ENVIANDO).setParameter("p", CampanhaEmail.PAUSADA)
				.executeUpdate();
		if (n == 0) {
			return false;
		}
		int ign = manager.createQuery("update CampanhaEmailDestinatario set situacao = :i "
				+ "where campanha.id = :id and situacao = :pend").setParameter("i", CampanhaEmailDestinatario.IGNORADO)
				.setParameter("id", id).setParameter("pend", CampanhaEmailDestinatario.PENDENTE).executeUpdate();
		manager.createQuery("update CampanhaEmail set ignorados = ignorados + :n where id = :id")
				.setParameter("n", ign).setParameter("id", id).executeUpdate();
		return true;
	}

	/** Volta os destinatários com erro para a fila (ex.: depois de corrigir o problema no SMTP). */
	@Transacional
	public int reenviarErros(Long id) {
		int n = manager.createQuery("update CampanhaEmailDestinatario set situacao = :pend, erro = null "
				+ "where campanha.id = :id and situacao = :erro").setParameter("pend", CampanhaEmailDestinatario.PENDENTE)
				.setParameter("id", id).setParameter("erro", CampanhaEmailDestinatario.ERRO).executeUpdate();
		if (n > 0) {
			manager.createQuery("update CampanhaEmail set erros = erros - :n where id = :id").setParameter("n", n)
					.setParameter("id", id).executeUpdate();
			// Se já tinha concluído, volta a enviar.
			manager.createQuery("update CampanhaEmail set situacao = :e, dataConclusao = null, proximoEnvio = :agora "
					+ "where id = :id and situacao = :conc").setParameter("e", CampanhaEmail.ENVIANDO)
					.setParameter("agora", new Date()).setParameter("id", id)
					.setParameter("conc", CampanhaEmail.CONCLUIDA).executeUpdate();
		}
		return n;
	}

	@Transacional
	public void excluir(Long id) {
		manager.createQuery("update CampanhaEmail set status = false where id = :id").setParameter("id", id)
				.executeUpdate();
	}

	/** Quantos e-mails promocionais já saíram hoje (todas as campanhas). */
	public long enviadosHoje() {
		return (Long) manager.createQuery("select count(d) from CampanhaEmailDestinatario d "
				+ "where d.situacao = :env and d.dataEnvio >= :hoje").setParameter("env", CampanhaEmailDestinatario.ENVIADO)
				.setParameter("hoje", inicioDoDia()).getSingleResult();
	}

	// ───────────────────────── processamento (agendador) ─────────────────────────

	/**
	 * Envia no máximo UM e-mail da campanha ativa mais antiga, se já passou o
	 * intervalo, se está na janela de horário e se o limite do dia não foi atingido.
	 *
	 * @return descrição curta do que aconteceu (para log)
	 */
	@Transacional
	@SuppressWarnings("unchecked")
	public String processarProximo() {
		List<CampanhaEmail> ativas = manager.createQuery("from CampanhaEmail where status = true and situacao = :e "
				+ "order by id").setParameter("e", CampanhaEmail.ENVIANDO).setMaxResults(1).getResultList();
		if (ativas.isEmpty()) {
			return "nenhuma campanha ativa";
		}
		CampanhaEmail c = ativas.get(0);
		Date agora = new Date();

		Calendar cal = Calendar.getInstance();
		int hora = cal.get(Calendar.HOUR_OF_DAY);
		int diaSemana = cal.get(Calendar.DAY_OF_WEEK);
		if (!Boolean.TRUE.equals(c.getEnviarFimDeSemana())
				&& (diaSemana == Calendar.SATURDAY || diaSemana == Calendar.SUNDAY)) {
			return "fim de semana";
		}
		if (hora < valor(c.getHoraInicio(), 8) || hora >= valor(c.getHoraFim(), 18)) {
			return "fora do horario";
		}
		if (c.getProximoEnvio() != null && agora.before(c.getProximoEnvio())) {
			return "aguardando intervalo";
		}
		if (enviadosHoje() >= valor(c.getLimiteDiario(), 500)) {
			return "limite diario atingido";
		}

		// Pula (sem esperar o intervalo) quem se descadastrou depois que a campanha foi criada.
		Set<String> descadastrados = emailsDescadastrados();
		CampanhaEmailDestinatario d = null;
		for (int tentativas = 0; tentativas < 50; tentativas++) {
			List<CampanhaEmailDestinatario> prox = manager.createQuery("from CampanhaEmailDestinatario "
					+ "where campanha.id = :id and situacao = :pend order by id").setParameter("id", c.getId())
					.setParameter("pend", CampanhaEmailDestinatario.PENDENTE).setMaxResults(1).getResultList();
			if (prox.isEmpty()) {
				break;
			}
			CampanhaEmailDestinatario candidato = prox.get(0);
			if (descadastrados.contains(EnviarEmailPromocional.normalizar(candidato.getEmail()))) {
				candidato.setSituacao(CampanhaEmailDestinatario.IGNORADO);
				candidato.setErro("Descadastrado");
				manager.flush();
				incrementar(c.getId(), "ignorados");
				continue;
			}
			d = candidato;
			break;
		}

		if (d == null) {
			manager.createQuery("update CampanhaEmail set situacao = :conc, dataConclusao = :agora "
					+ "where id = :id and situacao = :e").setParameter("conc", CampanhaEmail.CONCLUIDA)
					.setParameter("agora", agora).setParameter("id", c.getId())
					.setParameter("e", CampanhaEmail.ENVIANDO).executeUpdate();
			return "campanha " + c.getId() + " concluida";
		}

		try {
			String corpo = personalizar(c.getCorpoHtml(), d.getNome());
			EnviarEmailPromocional.enviar(d.getEmail(), personalizarTexto(c.getAssunto(), d.getNome()), corpo,
					c.getResponderPara());

			d.setSituacao(CampanhaEmailDestinatario.ENVIADO);
			d.setDataEnvio(new Date());
			d.setErro(null);
			manager.createQuery("update CampanhaEmail set enviados = enviados + 1, errosConsecutivos = 0, "
					+ "ultimoEnvio = :agora, proximoEnvio = :prox where id = :id").setParameter("agora", new Date())
					.setParameter("prox", proximoEnvio(c.getIntervaloSegundos())).setParameter("id", c.getId())
					.executeUpdate();
			return "enviado para " + d.getEmail();

		} catch (Exception e) {
			String msg = descreverErro(e);
			if (erroDoDestinatario(e)) {
				// Problema do endereço (não existe, caixa cheia...): marca e segue para o próximo.
				d.setSituacao(CampanhaEmailDestinatario.ERRO);
				d.setDataEnvio(new Date());
				d.setErro(msg);
				manager.createQuery("update CampanhaEmail set erros = erros + 1, proximoEnvio = :prox "
						+ "where id = :id").setParameter("prox", proximoEnvio(c.getIntervaloSegundos()))
						.setParameter("id", c.getId()).executeUpdate();
				return "erro no destinatario " + d.getEmail() + ": " + msg;
			}

			// Problema do servidor/conta (limite de envio, autenticação, conexão): mantém o
			// destinatário na fila e espera cada vez mais; na 5ª falha seguida, pausa.
			d.setErro(msg);
			int consecutivos = valor(c.getErrosConsecutivos(), 0) + 1;
			if (consecutivos >= MAX_ERROS_CONSECUTIVOS) {
				manager.createQuery("update CampanhaEmail set errosConsecutivos = :n, situacao = :p, "
						+ "motivoPausa = :m where id = :id and situacao = :e").setParameter("n", consecutivos)
						.setParameter("p", CampanhaEmail.PAUSADA)
						.setParameter("m", limitar("Pausada automaticamente após " + consecutivos
								+ " falhas seguidas do servidor de e-mail (possível limite de envio do provedor). "
								+ "Último erro: " + msg, 500))
						.setParameter("id", c.getId()).setParameter("e", CampanhaEmail.ENVIANDO).executeUpdate();
			} else {
				Date espera = new Date(System.currentTimeMillis() + consecutivos * 5L * 60 * 1000);
				manager.createQuery("update CampanhaEmail set errosConsecutivos = :n, proximoEnvio = :prox "
						+ "where id = :id").setParameter("n", consecutivos).setParameter("prox", espera)
						.setParameter("id", c.getId()).executeUpdate();
			}
			return "falha do servidor (" + consecutivos + "): " + msg;
		}
	}

	private void incrementar(Long campanhaId, String campo) {
		manager.createQuery("update CampanhaEmail set " + campo + " = " + campo + " + 1 where id = :id")
				.setParameter("id", campanhaId).executeUpdate();
	}

	private static Date proximoEnvio(Integer intervaloSegundos) {
		int base = Math.max(5, valor(intervaloSegundos, 30));
		double fator = 0.7 + RANDOM.nextDouble() * 0.6; // 70% a 130%
		return new Date(System.currentTimeMillis() + (long) (base * fator * 1000));
	}

	/** Erros permanentes do endereço (5xx de destinatário), em que não adianta tentar de novo. */
	private static boolean erroDoDestinatario(Exception e) {
		if (e instanceof javax.mail.internet.AddressException) {
			return true;
		}
		if (e instanceof javax.mail.SendFailedException) {
			javax.mail.SendFailedException s = (javax.mail.SendFailedException) e;
			if (s.getInvalidAddresses() != null && s.getInvalidAddresses().length > 0) {
				return true;
			}
		}
		String m = descreverErro(e).toLowerCase();
		return m.contains("user unknown") || m.contains("mailbox unavailable") || m.contains("no such user")
				|| m.contains("does not exist") || m.contains("recipient address rejected")
				|| m.contains("invalid address") || m.contains("mailbox full") || m.contains("550 5.1.1");
	}

	private static String descreverErro(Throwable e) {
		StringBuilder sb = new StringBuilder();
		Throwable t = e;
		int nivel = 0;
		while (t != null && nivel++ < 3) {
			if (sb.length() > 0) {
				sb.append(" | ");
			}
			sb.append(t.getClass().getSimpleName()).append(": ").append(t.getMessage());
			Throwable prox = t instanceof javax.mail.MessagingException
					? ((javax.mail.MessagingException) t).getNextException()
					: t.getCause();
			t = prox == t ? null : prox;
		}
		return limitar(sb.toString(), 900);
	}

	// ───────────────────────── personalização ─────────────────────────

	/** Substitui {nome} no corpo HTML pelo nome do cliente (escapado). */
	public static String personalizar(String html, String nome) {
		if (html == null) {
			return "";
		}
		return html.replace("{nome}", EnviarEmailPromocional.escaparHtml(nomeExibicao(nome)));
	}

	public static String personalizarTexto(String texto, String nome) {
		return texto == null ? "" : texto.replace("{nome}", nomeExibicao(nome));
	}

	private static String nomeExibicao(String nome) {
		return nome == null || nome.trim().isEmpty() ? "Cliente" : nome.trim();
	}

	// ───────────────────────── descadastro ─────────────────────────

	@SuppressWarnings("unchecked")
	public Set<String> emailsDescadastrados() {
		List<String> l = manager.createQuery("select e.email from EmailDescadastrado e where e.status = true")
				.getResultList();
		Set<String> s = new HashSet<>();
		for (String e : l) {
			s.add(EnviarEmailPromocional.normalizar(e));
		}
		return s;
	}

	@SuppressWarnings("unchecked")
	public List<EmailDescadastrado> listarDescadastrados() {
		return manager.createQuery("from EmailDescadastrado where status = true order by data desc").getResultList();
	}

	/** @return true se o e-mail foi descadastrado agora; false se já estava. */
	@Transacional
	public boolean descadastrar(String email, String origem) {
		String e = EnviarEmailPromocional.normalizar(email);
		if (e.isEmpty() || emailsDescadastrados().contains(e)) {
			return false;
		}
		EmailDescadastrado d = new EmailDescadastrado();
		d.setEmail(e);
		d.setOrigem(origem);
		d.setData(new Date());
		manager.persist(d);
		return true;
	}

	@Transacional
	public void removerDescadastro(Long id) {
		manager.createQuery("update EmailDescadastrado set status = false where id = :id").setParameter("id", id)
				.executeUpdate();
	}

	// ───────────────────────── util ─────────────────────────

	private static Date inicioDoDia() {
		Calendar c = Calendar.getInstance();
		c.set(Calendar.HOUR_OF_DAY, 0);
		c.set(Calendar.MINUTE, 0);
		c.set(Calendar.SECOND, 0);
		c.set(Calendar.MILLISECOND, 0);
		return c.getTime();
	}

	private static int valor(Integer v, int padrao) {
		return v == null ? padrao : v;
	}

	private static String limitar(String s, int max) {
		return s == null || s.length() <= max ? s : s.substring(0, max);
	}
}
