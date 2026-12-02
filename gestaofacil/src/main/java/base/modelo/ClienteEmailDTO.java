package base.modelo;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/** Cliente resumido (só o necessário) para a seleção de destinatários da campanha de e-mail. */
public class ClienteEmailDTO implements Serializable {

	private static final long serialVersionUID = 1L;

	private Long id;
	private String nome;
	/** E-mails válidos do cliente: o principal primeiro, depois os secundários. */
	private List<String> emails = new ArrayList<>();
	/** Quantos desses e-mails estão descadastrados (não vão receber). */
	private int descadastrados;

	public ClienteEmailDTO(Long id, String nome) {
		this.id = id;
		this.nome = nome;
	}

	public String getEmailsTexto() {
		return String.join(", ", emails);
	}

	public boolean isTemEmail() {
		return !emails.isEmpty();
	}

	public Long getId() { return id; }
	public String getNome() { return nome; }
	public List<String> getEmails() { return emails; }
	public int getDescadastrados() { return descadastrados; }
	public void setDescadastrados(int descadastrados) { this.descadastrados = descadastrados; }

	@Override
	public int hashCode() {
		return id == null ? 0 : id.hashCode();
	}

	@Override
	public boolean equals(Object obj) {
		return obj instanceof ClienteEmailDTO && id != null && id.equals(((ClienteEmailDTO) obj).id);
	}
}
