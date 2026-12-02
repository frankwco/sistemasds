package base.modelo;

import java.io.Serializable;
import java.text.SimpleDateFormat;
import java.util.Date;

import javax.persistence.Column;
import javax.persistence.Entity;
import javax.persistence.GeneratedValue;
import javax.persistence.GenerationType;
import javax.persistence.Id;
import javax.persistence.Index;
import javax.persistence.ManyToOne;
import javax.persistence.Table;
import javax.persistence.Temporal;
import javax.persistence.TemporalType;
import javax.persistence.Transient;

/** Um e-mail da fila de uma {@link CampanhaEmail}. */
@Entity
@Table(name = "campanha_email_destinatario", indexes = {
		@Index(name = "idx_ced_campanha_situacao", columnList = "campanha_id,situacao"),
		@Index(name = "idx_ced_data_envio", columnList = "dataEnvio") })
public class CampanhaEmailDestinatario implements Serializable {

	private static final long serialVersionUID = 1L;

	public static final String PENDENTE = "PENDENTE";
	public static final String ENVIADO = "ENVIADO";
	public static final String ERRO = "ERRO";
	/** Nao enviado de proposito (descadastrado, campanha cancelada...). */
	public static final String IGNORADO = "IGNORADO";

	@Id
	@GeneratedValue(strategy = GenerationType.AUTO)
	private Long id;

	private Boolean status = true;

	@ManyToOne
	private CampanhaEmail campanha;

	private Long clienteId;

	@Column(length = 255)
	private String nome;

	@Column(length = 200)
	private String email;

	@Column(length = 20)
	private String situacao = PENDENTE;

	@Temporal(TemporalType.TIMESTAMP)
	private Date dataEnvio;

	@Column(length = 1000)
	private String erro;

	@Transient
	public String getDataEnvioFormatada() {
		return dataEnvio == null ? "" : new SimpleDateFormat("dd/MM/yyyy HH:mm").format(dataEnvio);
	}

	public Long getId() { return id; }
	public void setId(Long id) { this.id = id; }
	public Boolean getStatus() { return status; }
	public void setStatus(Boolean status) { this.status = status; }
	public CampanhaEmail getCampanha() { return campanha; }
	public void setCampanha(CampanhaEmail campanha) { this.campanha = campanha; }
	public Long getClienteId() { return clienteId; }
	public void setClienteId(Long clienteId) { this.clienteId = clienteId; }
	public String getNome() { return nome; }
	public void setNome(String nome) { this.nome = nome; }
	public String getEmail() { return email; }
	public void setEmail(String email) { this.email = email; }
	public String getSituacao() { return situacao; }
	public void setSituacao(String situacao) { this.situacao = situacao; }
	public Date getDataEnvio() { return dataEnvio; }
	public void setDataEnvio(Date dataEnvio) { this.dataEnvio = dataEnvio; }
	public String getErro() { return erro; }
	public void setErro(String erro) { this.erro = erro; }
}
