package util;

import java.util.Properties;

import javax.mail.Authenticator;
import javax.mail.Message;
import javax.mail.MessagingException;
import javax.mail.Multipart;
import javax.mail.PasswordAuthentication;
import javax.mail.Session;
import javax.mail.Transport;
import javax.mail.internet.InternetAddress;
import javax.mail.internet.MimeBodyPart;
import javax.mail.internet.MimeMessage;
import javax.mail.internet.MimeMultipart;


public class EnviarEmail {
	// Usados também por util.email.EnviarEmailPromocional.
	public static final String SMTP_HOST = "smtp.hostinger.com";
	public static final String SMTP_PORTA = "587";
	public static final String SMTP_USUARIO = "nao-responda@dsresiduos.com.br";
	public static final String SMTP_SENHA = "h5ai-aui1-lsvb-gtnu";

	/**
	 * Configuração SMTP única de todos os envios (coleta, cobrança, NFS-e,
	 * promocional). Porta 587 = conexão que vira criptografada com STARTTLS.
	 * Antes usava-se socketFactory SSL, que não tem efeito nesta porta: a
	 * conexão — inclusive usuário e senha — ia em texto puro.
	 */
	public static Properties propriedadesSmtp() {
		Properties prop = new Properties();
		prop.put("mail.smtp.host", SMTP_HOST);
		prop.put("mail.smtp.port", SMTP_PORTA);
		prop.put("mail.smtp.auth", "true");
		prop.put("mail.smtp.starttls.enable", "true");
		prop.put("mail.smtp.starttls.required", "true");
		prop.put("mail.smtp.ssl.protocols", "TLSv1.2 TLSv1.3");
		prop.put("mail.smtp.ssl.trust", SMTP_HOST);
		prop.put("mail.smtp.connectiontimeout", "20000");
		prop.put("mail.smtp.timeout", "30000");
		prop.put("mail.smtp.writetimeout", "30000");
		// Message-ID/EHLO com o domínio da empresa, não o nome interno do servidor.
		prop.put("mail.from", SMTP_USUARIO);
		prop.put("mail.smtp.localhost", "dsresiduos.com.br");
		return prop;
	}

	public static Session novaSessao() {
		return Session.getInstance(propriedadesSmtp(), new Authenticator() {
			@Override
			protected PasswordAuthentication getPasswordAuthentication() {
				return new PasswordAuthentication(SMTP_USUARIO, SMTP_SENHA);
			}
		});
	}

	public static Boolean enviarEmail(String destinatario, String titulo, String mensagem) {
		Boolean flag = false;
		try {
		Session session = novaSessao();
		Message message = new MimeMessage(session);
		message.setFrom(new InternetAddress("nao-responda@dsresiduos.com.br"));
		message.setRecipients(
		  Message.RecipientType.TO, InternetAddress.parse(destinatario));
		message.setSubject(titulo);

		String msg = mensagem;

		MimeBodyPart mimeBodyPart = new MimeBodyPart();
		mimeBodyPart.setContent(msg, "text/html");

		Multipart multipart = new MimeMultipart();
		multipart.addBodyPart(mimeBodyPart);

		message.setContent(multipart);

		
			Transport.send(message);
		} catch (Exception e) {
			System.out.println("AQUii");
			// TODO Auto-generated catch block
			e.printStackTrace();
			ExibirMensagem.exibirMensagem(Mensagem.ERRO_EMAIL +" "+e);
			return false;
		}
		return true;
	}
}
