package services;

import javax.enterprise.context.RequestScoped;
import javax.inject.Inject;
import javax.ws.rs.GET;
import javax.ws.rs.POST;
import javax.ws.rs.Path;
import javax.ws.rs.Produces;
import javax.ws.rs.QueryParam;
import javax.ws.rs.core.Response;

import base.service.CampanhaEmailService;
import util.email.EnviarEmailPromocional;

/**
 * Endpoints das campanhas de e-mail promocional (tela base/emailPromocional.xhtml).
 */
@RequestScoped
@Path("/emailPromocional")
public class ServicoEmailPromocional {

	/** Um envio por vez, mesmo que o agendador e uma chamada manual coincidam. */
	private static final Object LOCK = new Object();

	@Inject
	private CampanhaEmailService campanhaEmailService;

	/**
	 * Chamado pelo agendador interno (util.CampanhaEmailSchedulerListener) a cada
	 * poucos segundos; envia no máximo um e-mail por chamada.
	 */
	@GET
	@Path("/processar")
	@ExigeChaveApp
	@Produces("text/plain;charset=UTF-8")
	public Response processar() {
		synchronized (LOCK) {
			try {
				return Response.ok(campanhaEmailService.processarProximo()).build();
			} catch (Exception e) {
				e.printStackTrace();
				return Response.serverError().entity("erro: " + e.getMessage()).build();
			}
		}
	}

	/** Link "Descadastrar" do rodapé do e-mail. */
	@GET
	@Path("/descadastrar")
	@Produces("text/html;charset=UTF-8")
	public Response descadastrarGet(@QueryParam("e") String email, @QueryParam("t") String token) {
		return descadastrar(email, token, "link");
	}

	/** Descadastro com um clique (cabeçalho List-Unsubscribe-Post, usado pelo Gmail/Yahoo). */
	@POST
	@Path("/descadastrar")
	@Produces("text/html;charset=UTF-8")
	public Response descadastrarPost(@QueryParam("e") String email, @QueryParam("t") String token) {
		return descadastrar(email, token, "um clique");
	}

	private Response descadastrar(String email, String token, String origem) {
		if (!EnviarEmailPromocional.tokenValido(email, token)) {
			return Response.status(400).entity(pagina("Link inválido",
					"Este link de descadastro não é válido. Se quiser deixar de receber nossos e-mails, "
							+ "responda a qualquer mensagem pedindo o descadastro."))
					.build();
		}
		try {
			campanhaEmailService.descadastrar(email, origem);
		} catch (Exception e) {
			e.printStackTrace();
			return Response.serverError().entity(pagina("Não foi possível concluir",
					"Tente novamente em alguns minutos.")).build();
		}
		return Response.ok(pagina("Descadastro realizado",
				"O e-mail <b>" + EnviarEmailPromocional.escaparHtml(EnviarEmailPromocional.normalizar(email))
						+ "</b> não receberá mais mensagens promocionais da DS Resíduos. "
						+ "Avisos importantes sobre o seu serviço (coletas, boletos, notas fiscais) continuam sendo enviados normalmente."))
				.build();
	}

	private static String pagina(String titulo, String texto) {
		return "<!DOCTYPE html><html lang='pt-BR'><head><meta charset='UTF-8'/>"
				+ "<meta name='viewport' content='width=device-width,initial-scale=1'/><title>" + titulo + "</title></head>"
				+ "<body style='margin:0;background:#f0f2f5;font-family:Arial,Helvetica,sans-serif;'>"
				+ "<div style='max-width:560px;margin:60px auto;background:#fff;border-radius:10px;border:1px solid #ddd;overflow:hidden;'>"
				+ "<div style='background:#2e7d32;padding:20px 32px;color:#fff;font-size:20px;font-weight:bold;'>DS Res&iacute;duos</div>"
				+ "<div style='padding:28px 32px;color:#212121;font-size:15px;line-height:1.5;'><h2 style='margin-top:0;font-size:19px;'>"
				+ titulo + "</h2><p>" + texto + "</p></div></div></body></html>";
	}
}
