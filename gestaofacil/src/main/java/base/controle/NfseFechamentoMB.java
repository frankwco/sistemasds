package base.controle;

import java.io.Serializable;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.faces.view.ViewScoped;
import javax.inject.Inject;
import javax.inject.Named;

import base.modelo.NotaFiscalServico;
import dao.GenericDAO;

/**
 * Situação da NFS-e de cada fechamento, para a tela de Fechamento do Mês.
 * Lê as notas (que guardam de qual fechamento saíram), então não depende de
 * nada gravado no fechamento.
 */
@ViewScoped
@Named("nfseFechamentoMB")
public class NfseFechamentoMB implements Serializable {

	private static final long serialVersionUID = 1L;

	@Inject
	private GenericDAO<NotaFiscalServico> daoNota;

	/** fechamento -> nota mais relevante (emitida > pendente > cancelada > rejeitada). */
	private Map<Long, NotaFiscalServico> porFechamento;

	private Map<Long, NotaFiscalServico> mapa() {
		if (porFechamento == null) {
			porFechamento = new HashMap<>();
			List<NotaFiscalServico> notas = daoNota.listar(NotaFiscalServico.class,
					"fechamentoMes is not null order by dataEmissao, id");
			for (NotaFiscalServico n : notas) {
				Long id = n.getFechamentoMes().getId();
				NotaFiscalServico atual = porFechamento.get(id);
				// mesma prioridade: a mais recente vence (a lista vem em ordem de emissão)
				if (atual == null || peso(n) >= peso(atual)) {
					porFechamento.put(id, n);
				}
			}
		}
		return porFechamento;
	}

	private static int peso(NotaFiscalServico n) {
		if (n.isEmitida()) {
			return 4;
		}
		if (n.isPendente()) {
			return 3;
		}
		if (n.isCancelada()) {
			return 2;
		}
		return 1;
	}

	/** Nota do fechamento, ou null se nenhuma foi gerada por ele. */
	public NotaFiscalServico nota(Long fechamentoId) {
		return fechamentoId == null ? null : mapa().get(fechamentoId);
	}

	/** Texto da etiqueta: "NFS-e nº 245 emitida", "NFS-e cancelada"... */
	public String rotulo(Long fechamentoId) {
		NotaFiscalServico n = nota(fechamentoId);
		if (n == null) {
			return null;
		}
		String numero = n.getNumeroNfse() == null ? "" : " nº " + n.getNumeroNfse();
		String situacao = n.getSituacao() == null ? "" : n.getSituacao().toLowerCase();
		String teste = n.getAmbiente() != null && n.getAmbiente() == 2 ? " (teste)" : "";
		return "NFS-e" + numero + " " + situacao + teste;
	}

	/** Classe CSS da etiqueta conforme a situação. */
	public String classe(Long fechamentoId) {
		NotaFiscalServico n = nota(fechamentoId);
		if (n == null) {
			return "";
		}
		if (n.isEmitida()) {
			return "success";
		}
		if (n.isPendente()) {
			return "warning";
		}
		if (n.isCancelada()) {
			return "";
		}
		return "danger";
	}

	public boolean isCancelada(Long fechamentoId) {
		NotaFiscalServico n = nota(fechamentoId);
		return n != null && n.isCancelada();
	}
}
