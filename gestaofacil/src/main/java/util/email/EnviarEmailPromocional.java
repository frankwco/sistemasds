package util.email;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import javax.mail.Authenticator;
import javax.mail.Message;
import javax.mail.PasswordAuthentication;
import javax.mail.Session;
import javax.mail.Transport;
import javax.mail.internet.InternetAddress;
import javax.mail.internet.MimeBodyPart;
import javax.mail.internet.MimeMessage;
import javax.mail.internet.MimeMultipart;

import util.EnviarEmail;

/**
 * Envio de e-mail promocional (campanhas) preparado para não cair em spam:
 * <ul>
 * <li>um destinatário por mensagem (nunca lista em CC/BCC);</li>
 * <li>remetente com nome ("DS Resíduos") e Reply-To opcional para um e-mail
 * que alguém lê;</li>
 * <li>corpo multipart/alternative (texto puro + HTML), em UTF-8;</li>
 * <li>cabeçalhos List-Unsubscribe / List-Unsubscribe-Post (descadastro com um
 * clique, exigido pelo Gmail/Yahoo para remetentes em massa) e link de
 * descadastro visível no rodapé.</li>
 * </ul>
 * Diferente de util.EnviarEmail, lança a exceção (em vez de mostrar growl),
 * porque roda fora do JSF, no agendador em background.
 */
public class EnviarEmailPromocional {

	/** URL pública da aplicação, usada no link de descadastro. */
	public static final String URL_PUBLICA = System.getProperty("gestaofacil.urlPublica",
			"https://alcsistemas.com.br/gestaofacil");

	private static final String SEGREDO = System.getProperty("emailPromocional.segredo",
			"gf-promo-3b8e1d6a-9c47-4f2e-a5d0-7e61c2b9f843");

	private static final String NOME_REMETENTE = "DS Resíduos";

	private static Session session;

	private static synchronized Session getSession() {
		if (session == null) {
			Properties prop = new Properties();
			prop.put("mail.smtp.host", EnviarEmail.SMTP_HOST);
			prop.put("mail.smtp.port", EnviarEmail.SMTP_PORTA);
			prop.put("mail.smtp.auth", "true");
			// Porta 587 = conexão em texto puro que vira TLS com STARTTLS. Sem isto,
			// usuário/senha e e-mails trafegavam sem criptografia (o socketFactory SSL
			// que os outros envios configuram não tem efeito nesta porta).
			prop.put("mail.smtp.starttls.enable", "true");
			prop.put("mail.smtp.starttls.required", "true");
			prop.put("mail.smtp.ssl.protocols", "TLSv1.2 TLSv1.3");
			prop.put("mail.smtp.ssl.trust", EnviarEmail.SMTP_HOST);
			prop.put("mail.smtp.connectiontimeout", "20000");
			prop.put("mail.smtp.timeout", "30000");
			prop.put("mail.smtp.writetimeout", "30000");
			// Sem isto o Message-ID e o EHLO usam o nome interno da máquina do
			// servidor (ex.: "@localhost"), o que filtros de spam penalizam.
			prop.put("mail.from", EnviarEmail.SMTP_USUARIO);
			prop.put("mail.smtp.localhost", "dsresiduos.com.br");
			session = Session.getInstance(prop, new Authenticator() {
				@Override
				protected PasswordAuthentication getPasswordAuthentication() {
					return new PasswordAuthentication(EnviarEmail.SMTP_USUARIO, EnviarEmail.SMTP_SENHA);
				}
			});
		}
		return session;
	}

	/**
	 * Envia um e-mail promocional.
	 *
	 * @param corpoInternoHtml só o miolo da mensagem (já personalizado); o
	 *                         cabeçalho/rodapé padrão e o link de descadastro são
	 *                         adicionados aqui.
	 * @return a resposta final do servidor SMTP (ex.: "250 2.0.0 Ok: queued as ABC123")
	 */
	public static String enviar(String destinatario, String assunto, String corpoInternoHtml, String responderPara)
			throws Exception {
		String html = montarHtml(corpoInternoHtml, destinatario);
		String texto = htmlParaTexto(corpoInternoHtml) + "\n\n--\nDS Resíduos - dsresiduos.com.br\n"
				+ "Para não receber mais estes e-mails, acesse: " + linkDescadastro(destinatario) + "\n";

		MimeMessage message = new MimeMessage(getSession());
		message.setFrom(new InternetAddress(EnviarEmail.SMTP_USUARIO, NOME_REMETENTE, "UTF-8"));
		message.setRecipients(Message.RecipientType.TO, InternetAddress.parse(destinatario, true));
		if (responderPara != null && !responderPara.trim().isEmpty()) {
			message.setReplyTo(InternetAddress.parse(responderPara.trim(), true));
		}
		message.setSubject(assunto, "UTF-8");
		message.setHeader("List-Unsubscribe", "<" + linkDescadastro(destinatario) + ">, <mailto:"
				+ EnviarEmail.SMTP_USUARIO + "?subject=descadastrar>");
		message.setHeader("List-Unsubscribe-Post", "List-Unsubscribe=One-Click");

		MimeBodyPart parteTexto = new MimeBodyPart();
		parteTexto.setText(texto, "UTF-8");
		MimeBodyPart parteHtml = new MimeBodyPart();
		parteHtml.setContent(html, "text/html; charset=UTF-8");

		MimeMultipart alternativa = new MimeMultipart("alternative");
		alternativa.addBodyPart(parteTexto);
		alternativa.addBodyPart(parteHtml);
		message.setContent(alternativa);
		message.saveChanges();

		// Transport explícito (em vez de Transport.send) para guardar a resposta do
		// servidor — "250 ... queued as XXXX" — e conseguir rastrear o e-mail na
		// Hostinger quando ele é aceito mas não chega.
		Transport transport = getSession().getTransport("smtp");
		try {
			transport.connect(EnviarEmail.SMTP_HOST, Integer.parseInt(EnviarEmail.SMTP_PORTA),
					EnviarEmail.SMTP_USUARIO, EnviarEmail.SMTP_SENHA);
			transport.sendMessage(message, message.getAllRecipients());
			String resposta = transport instanceof com.sun.mail.smtp.SMTPTransport
					? ((com.sun.mail.smtp.SMTPTransport) transport).getLastServerResponse()
					: "";
			resposta = resposta == null ? "" : resposta.trim();
			System.out.println("[EmailPromocional] " + destinatario + " -> " + resposta + " | Message-ID "
					+ message.getMessageID());
			return resposta;
		} finally {
			try {
				transport.close();
			} catch (Exception ignorado) {
				// nada a fazer
			}
		}
	}

	/** HTML completo (template padrão + rodapé de descadastro). */
	public static String montarHtml(String corpoInternoHtml, String destinatario) {
		StringBuilder sb = new StringBuilder();
		sb.append("<div style='font-size:15px;color:#212121;line-height:1.55;'>")
				.append(corpoInternoHtml == null ? "" : corpoInternoHtml).append("</div>");
		sb.append("<p style='font-size:11px;color:#9e9e9e;margin:32px 0 0;border-top:1px solid #eee;padding-top:12px;'>")
				.append("Voc&ecirc; recebeu este e-mail por ser cliente da DS Res&iacute;duos. ")
				.append("N&atilde;o quer mais receber mensagens como esta? ")
				.append("<a href='").append(linkDescadastro(destinatario))
				.append("' style='color:#757575;'>Descadastrar</a>.</p>");
		return EmailTemplate.build(sb.toString());
	}

	public static String linkDescadastro(String email) {
		String e = normalizar(email);
		try {
			return URL_PUBLICA + "/rest/emailPromocional/descadastrar?e=" + URLEncoder.encode(e, "UTF-8") + "&t="
					+ token(e);
		} catch (Exception ex) {
			return URL_PUBLICA;
		}
	}

	/** Assinatura do e-mail, para que ninguém descadastre e-mails de terceiros. */
	public static String token(String email) {
		try {
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(new SecretKeySpec(SEGREDO.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
			byte[] h = mac.doFinal(normalizar(email).getBytes(StandardCharsets.UTF_8));
			StringBuilder sb = new StringBuilder();
			for (int i = 0; i < 12; i++) {
				sb.append(String.format("%02x", h[i]));
			}
			return sb.toString();
		} catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}

	public static boolean tokenValido(String email, String token) {
		return email != null && token != null && token(email).equalsIgnoreCase(token.trim());
	}

	public static String normalizar(String email) {
		return email == null ? "" : email.trim().toLowerCase();
	}

	/** Versão texto puro do HTML (parte text/plain da mensagem). */
	public static String htmlParaTexto(String html) {
		if (html == null) {
			return "";
		}
		String t = html.replaceAll("(?i)<br\\s*/?>", "\n").replaceAll("(?i)</(p|div|h[1-6]|li|tr)>", "\n")
				.replaceAll("(?i)<li[^>]*>", "- ").replaceAll("<[^>]+>", "");
		t = t.replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
				.replace("&quot;", "\"").replace("&#39;", "'");
		return t.replaceAll("[ \\t]+", " ").replaceAll("\\n\\s*\\n\\s*\\n+", "\n\n").trim();
	}

	public static String escaparHtml(String s) {
		if (s == null) {
			return "";
		}
		return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
	}
}
