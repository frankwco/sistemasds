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
 * Campanha de e-mail promocional (ex.: mensagem de Ano Novo) enviada aos
 * clientes aos poucos, por um agendador em background
 * (util.CampanhaEmailSchedulerListener), para nao cair em spam nem estourar o
 * limite do provedor SMTP.
 */
@Entity
@Table(name = "campanha_email")
public class CampanhaEmail implements Serializable {

	private static final long serialVersionUID = 1L;

	public static final String ENVIANDO = "ENVIANDO";
	public static final String PAUSADA = "PAUSADA";
	public static final String CONCLUIDA = "CONCLUIDA";
	public static final String CANCELADA = "CANCELADA";

	@Id
	@GeneratedValue(strategy = GenerationType.AUTO)
	private Long id;

	private Boolean status = true;

	@Column(length = 200)
	private String assunto;

	@Column(columnDefinition = "MEDIUMTEXT")
	private String corpoHtml;

	@Column(length = 20)
	private String situacao = ENVIANDO;

	@Column(length = 500)
	private String motivoPausa;

	@Column(length = 150)
	private String responderPara;

	@Column(length = 150)
	private String usuario;

	/** Intervalo medio entre um e-mail e o proximo (o real varia +-30%). */
	private Integer intervaloSegundos = 30;
	/** Maximo de e-mails promocionais por dia (somando todas as campanhas). */
	private Integer limiteDiario = 500;
	private Integer horaInicio = 8;
	private Integer horaFim = 18;
	private Boolean enviarFimDeSemana = false;

	private Integer totalDestinatarios = 0;
	private Integer enviados = 0;
	private Integer erros = 0;
	private Integer ignorados = 0;
	private Integer errosConsecutivos = 0;

	@Temporal(TemporalType.TIMESTAMP)
	private Date dataCriacao = new Date();
	@Temporal(TemporalType.TIMESTAMP)
	private Date proximoEnvio;
	@Temporal(TemporalType.TIMESTAMP)
	private Date ultimoEnvio;
	@Temporal(TemporalType.TIMESTAMP)
	private Date dataConclusao;

	@Transient
	public int getPendentes() {
		return Math.max(0, n(totalDestinatarios) - n(enviados) - n(erros) - n(ignorados));
	}

	@Transient
	public int getPercentual() {
		if (n(totalDestinatarios) == 0) {
			return 100;
		}
		return (int) Math.round(100.0 * (n(totalDestinatarios) - getPendentes()) / n(totalDestinatarios));
	}

	@Transient
	public String getSituacaoDescricao() {
		if (ENVIANDO.equals(situacao)) {
			return "Enviando";
		}
		if (PAUSADA.equals(situacao)) {
			return "Pausada";
		}
		if (CONCLUIDA.equals(situacao)) {
			return "Concluída";
		}
		if (CANCELADA.equals(situacao)) {
			return "Cancelada";
		}
		return situacao;
	}

	@Transient
	public boolean isEnviando() {
		return ENVIANDO.equals(situacao);
	}

	@Transient
	public boolean isPausada() {
		return PAUSADA.equals(situacao);
	}

	@Transient
	public boolean isFinalizada() {
		return CONCLUIDA.equals(situacao) || CANCELADA.equals(situacao);
	}

	@Transient
	public String getDataCriacaoFormatada() {
		return dataCriacao == null ? "" : new SimpleDateFormat("dd/MM/yyyy HH:mm").format(dataCriacao);
	}

	@Transient
	public String getUltimoEnvioFormatado() {
		return ultimoEnvio == null ? "-" : new SimpleDateFormat("dd/MM HH:mm").format(ultimoEnvio);
	}

	/** Estimativa simples de quanto tempo de envio ainda falta. */
	@Transient
	public String getEstimativa() {
		int pend = getPendentes();
		if (pend == 0 || isFinalizada()) {
			return "-";
		}
		int horasJanela = Math.max(1, n(horaFim) - n(horaInicio));
		int porHora = Math.max(1, 3600 / Math.max(1, n(intervaloSegundos)));
		int porDia = Math.max(1, Math.min(n(limiteDiario), porHora * horasJanela));
		if (pend <= porDia) {
			double horas = (double) pend / porHora;
			return horas < 1 ? "menos de 1 hora" : "~" + (int) Math.ceil(horas) + " horas";
		}
		int dias = (int) Math.ceil((double) pend / porDia);
		return "~" + dias + " dias de envio";
	}

	private static int n(Integer v) {
		return v == null ? 0 : v;
	}

	public Long getId() { return id; }
	public void setId(Long id) { this.id = id; }
	public Boolean getStatus() { return status; }
	public void setStatus(Boolean status) { this.status = status; }
	public String getAssunto() { return assunto; }
	public void setAssunto(String assunto) { this.assunto = assunto; }
	public String getCorpoHtml() { return corpoHtml; }
	public void setCorpoHtml(String corpoHtml) { this.corpoHtml = corpoHtml; }
	public String getSituacao() { return situacao; }
	public void setSituacao(String situacao) { this.situacao = situacao; }
	public String getMotivoPausa() { return motivoPausa; }
	public void setMotivoPausa(String motivoPausa) { this.motivoPausa = motivoPausa; }
	public String getResponderPara() { return responderPara; }
	public void setResponderPara(String responderPara) { this.responderPara = responderPara; }
	public String getUsuario() { return usuario; }
	public void setUsuario(String usuario) { this.usuario = usuario; }
	public Integer getIntervaloSegundos() { return intervaloSegundos; }
	public void setIntervaloSegundos(Integer intervaloSegundos) { this.intervaloSegundos = intervaloSegundos; }
	public Integer getLimiteDiario() { return limiteDiario; }
	public void setLimiteDiario(Integer limiteDiario) { this.limiteDiario = limiteDiario; }
	public Integer getHoraInicio() { return horaInicio; }
	public void setHoraInicio(Integer horaInicio) { this.horaInicio = horaInicio; }
	public Integer getHoraFim() { return horaFim; }
	public void setHoraFim(Integer horaFim) { this.horaFim = horaFim; }
	public Boolean getEnviarFimDeSemana() { return enviarFimDeSemana; }
	public void setEnviarFimDeSemana(Boolean enviarFimDeSemana) { this.enviarFimDeSemana = enviarFimDeSemana; }
	public Integer getTotalDestinatarios() { return totalDestinatarios; }
	public void setTotalDestinatarios(Integer totalDestinatarios) { this.totalDestinatarios = totalDestinatarios; }
	public Integer getEnviados() { return enviados; }
	public void setEnviados(Integer enviados) { this.enviados = enviados; }
	public Integer getErros() { return erros; }
	public void setErros(Integer erros) { this.erros = erros; }
	public Integer getIgnorados() { return ignorados; }
	public void setIgnorados(Integer ignorados) { this.ignorados = ignorados; }
	public Integer getErrosConsecutivos() { return errosConsecutivos; }
	public void setErrosConsecutivos(Integer errosConsecutivos) { this.errosConsecutivos = errosConsecutivos; }
	public Date getDataCriacao() { return dataCriacao; }
	public void setDataCriacao(Date dataCriacao) { this.dataCriacao = dataCriacao; }
	public Date getProximoEnvio() { return proximoEnvio; }
	public void setProximoEnvio(Date proximoEnvio) { this.proximoEnvio = proximoEnvio; }
	public Date getUltimoEnvio() { return ultimoEnvio; }
	public void setUltimoEnvio(Date ultimoEnvio) { this.ultimoEnvio = ultimoEnvio; }
	public Date getDataConclusao() { return dataConclusao; }
	public void setDataConclusao(Date dataConclusao) { this.dataConclusao = dataConclusao; }

	@Override
	public int hashCode() {
		return id == null ? 0 : id.hashCode();
	}

	@Override
	public boolean equals(Object obj) {
		if (this == obj) {
			return true;
		}
		if (!(obj instanceof CampanhaEmail)) {
			return false;
		}
		CampanhaEmail o = (CampanhaEmail) obj;
		return id != null && id.equals(o.id);
	}
}
