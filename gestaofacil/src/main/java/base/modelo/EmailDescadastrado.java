package base.modelo;

import java.io.Serializable;
import java.text.SimpleDateFormat;
import java.util.Date;

import javax.persistence.Column;
import javax.persistence.Entity;
import javax.persistence.GeneratedValue;
import javax.persistence.GenerationType;
import javax.persistence.Id;
import javax.persistence.Table;
import javax.persistence.Temporal;
import javax.persistence.TemporalType;
import javax.persistence.Transient;

/**
 * E-mail que pediu para nao receber mais e-mails promocionais (link
 * "descadastrar" no rodape, ou cadastrado manualmente na tela). Nao afeta os
 * e-mails operacionais (coleta, cobranca, NFS-e).
 */
@Entity
@Table(name = "email_descadastrado")
public class EmailDescadastrado implements Serializable {

	private static final long serialVersionUID = 1L;

	@Id
	@GeneratedValue(strategy = GenerationType.AUTO)
	private Long id;

	private Boolean status = true;

	@Column(length = 200)
	private String email;

	@Temporal(TemporalType.TIMESTAMP)
	private Date data = new Date();

	@Column(length = 50)
	private String origem;

	@Transient
	public String getDataFormatada() {
		return data == null ? "" : new SimpleDateFormat("dd/MM/yyyy HH:mm").format(data);
	}

	public Long getId() { return id; }
	public void setId(Long id) { this.id = id; }
	public Boolean getStatus() { return status; }
	public void setStatus(Boolean status) { this.status = status; }
	public String getEmail() { return email; }
	public void setEmail(String email) { this.email = email; }
	public Date getData() { return data; }
	public void setData(Date data) { this.data = data; }
	public String getOrigem() { return origem; }
	public void setOrigem(String origem) { this.origem = origem; }
}
