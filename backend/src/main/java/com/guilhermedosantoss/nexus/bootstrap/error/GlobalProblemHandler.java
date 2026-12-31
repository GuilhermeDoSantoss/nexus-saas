package com.guilhermedosantoss.nexus.bootstrap.error;

import com.guilhermedosantoss.nexus.shared.application.port.TransactionOutcomeUnknownException;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;
import jakarta.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.List;
import org.apache.tomcat.util.http.InvalidParameterException;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;
import org.springframework.validation.method.ParameterErrors;
import org.springframework.validation.method.ParameterValidationResult;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * O único tratador de exceções da aplicação: toda falha, seja qual for a origem, vira um problema
 * da RFC 9457 montado pela {@link ProblemDetailFactory}. Ele sai como esse documento JSON, ou como
 * uma página quando uma pessoa abriu o endereço no navegador ({@link ProblemRepresentation}).
 *
 * <p>As falhas são agrupadas pela origem, e cada grupo é traduzido de um jeito:
 *
 * <ul>
 *   <li><strong>Transporte HTTP e validação</strong>: exceções do Spring MVC, afuniladas pela
 *       classe base em {@link #handleExceptionInternal}. Os cabeçalhos calculados pelo framework
 *       (como {@code Allow}) são mantidos; as mensagens dele são trocadas pelos textos fixos de
 *       {@link PlatformError}.
 *   <li><strong>Autenticação e autorização</strong>: exceções do Spring Security. Chegam aqui dos
 *       controllers e da cadeia de filtros de segurança, que delega a esta classe para que uma
 *       requisição recusada antes de qualquer controller receba o mesmo corpo.
 *   <li><strong>Domínio e aplicação</strong>: {@link NexusException}. O módulo escolheu o código, a
 *       categoria e um detalhe publicável; esta classe só converte a categoria em status.
 *   <li><strong>Infraestrutura</strong>: uma dependência temporariamente fora do ar é relatada como
 *       503, para o cliente repetir; uma gravação cuja confirmação se perdeu é relatada como 500
 *       com um código próprio, para o cliente conferir antes; o resto é defeito, e é relatado como
 *       500.
 * </ul>
 *
 * <p>As falhas lançadas fora do servlet do Spring chegam aqui por três pontes, e as regras acima
 * valem para elas sem mudança: o ponto de entrada e o tratador de acesso negado da segurança, o
 * {@link ProblemTranslationFilter} para exceções lançadas por filtros, e o {@link
 * ContainerErrorController} para o que o container relata por conta própria.
 *
 * <p>Limite de segurança que precisa valer depois de qualquer mudança: a mensagem de uma exceção
 * que não é desta classe nunca é copiada para uma resposta. Só o {@link NexusException#detail()} é
 * publicado, porque o contrato dele diz que é seguro. O mesmo vale para as mensagens dos erros de
 * validação: a de uma constraint é escrita por quem desenvolve e é publicada; a de uma conversão é
 * gerada pelo framework e não é.
 *
 * <p>Declarar este bean substitui o tratador que o Spring Boot registraria com {@code
 * spring.mvc.problemdetails.enabled}; por isso aquela propriedade não é definida.
 */
@RestControllerAdvice
class GlobalProblemHandler extends ResponseEntityExceptionHandler {

  private final ProblemDetailFactory problems;
  private final ProblemLogger problemLogger;
  private final ProblemRepresentation representation;

  GlobalProblemHandler(
      ProblemDetailFactory problems,
      ProblemLogger problemLogger,
      ProblemRepresentation representation) {
    this.problems = problems;
    this.problemLogger = problemLogger;
    this.representation = representation;
  }

  /**
   * Funil único da classe base para as falhas de transporte HTTP e de validação. O corpo proposto
   * pelo framework é descartado e refeito a partir do catálogo, para o texto dele nunca virar parte
   * do contrato por acidente.
   *
   * <p>O status escolhido pelo framework é o que vale. A mesma classe de exceção pode ser um erro
   * do cliente ou um defeito do servidor: uma variável de caminho ausente e um valor de retorno
   * recusado são relatados pelo framework como 500, por classes que nos outros casos significam
   * 400. Por isso o catálogo de erros do cliente só é consultado para um status 4xx; o resto é
   * montado só com o status, o que mantém um defeito visível como erro do servidor.
   */
  @Override
  protected ResponseEntity<Object> handleExceptionInternal(
      Exception exception,
      Object frameworkBody,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest webRequest) {
    HttpServletRequest request = ((ServletWebRequest) webRequest).getRequest();
    ProblemDetail problem =
        status.is4xxClientError()
            ? clientProblem(exception, status, request)
            : problems.forStatus(status, request);
    problemLogger.record(problem, request, exception);
    passThroughIfCommitted(exception);
    return super.handleExceptionInternal(
        exception, problem, headers, HttpStatusCode.valueOf(problem.getStatus()), webRequest);
  }

  /**
   * Último passo da classe base, que enviaria o corpo como está. O corpo é sempre o problema
   * montado acima; o que se decide aqui é o formato em que ele sai.
   */
  @Override
  protected ResponseEntity<Object> createResponseEntity(
      Object body, HttpHeaders headers, HttpStatusCode status, WebRequest webRequest) {
    return representation.of(
        (ProblemDetail) body, headers, ((ServletWebRequest) webRequest).getRequest());
  }

  /** Problema de uma requisição que o framework recusou como erro do cliente. */
  private ProblemDetail clientProblem(
      Exception exception, HttpStatusCode status, HttpServletRequest request) {
    return switch (exception) {
      case MethodArgumentNotValidException invalid ->
          problems.create(PlatformError.VALIDATION_FAILED, violationsOf(invalid), request);
      case HandlerMethodValidationException invalid ->
          problems.create(PlatformError.VALIDATION_FAILED, violationsOf(invalid), request);
      // Um corpo sem tamanho declarado que passou do limite falha dentro da leitura do conversor;
      // ele embrulha a falha, que continua sendo a de um corpo grande demais, e não a de um corpo
      // malformado.
      case HttpMessageNotReadableException unreadable when isBodyTooLarge(unreadable) ->
          problems.create(PlatformError.BODY_TOO_LARGE, request);
      case HttpMessageNotReadableException unreadable ->
          problems.create(PlatformError.MALFORMED_BODY, request);
      case MethodArgumentTypeMismatchException mismatch ->
          problems.create(
              PlatformError.INVALID_PARAMETER, List.of(invalidFormat(mismatch.getName())), request);
      case MissingServletRequestParameterException missing ->
          problems.create(
              PlatformError.INVALID_PARAMETER,
              List.of(new ProblemViolation(missing.getParameterName(), "required", "is required")),
              request);
      case MissingRequestHeaderException missing ->
          problems.create(
              PlatformError.INVALID_PARAMETER,
              List.of(new ProblemViolation(missing.getHeaderName(), "required", "is required")),
              request);
      case ServletRequestBindingException binding ->
          problems.create(PlatformError.INVALID_PARAMETER, request);
      case MissingServletRequestPartException missingPart ->
          problems.create(PlatformError.INVALID_PARAMETER, request);
      default -> problems.forStatus(status, request);
    };
  }

  /** Falhas do domínio e da aplicação: o módulo já decidiu o que o cliente pode saber. */
  @ExceptionHandler(NexusException.class)
  ResponseEntity<Object> handleBusinessFailure(NexusException failure, HttpServletRequest request) {
    ProblemType type = ProblemType.of(failure.category());
    ProblemDetail problem = problems.create(type, failure.code(), failure.detail(), request);
    return respond(problem, request, failure);
  }

  /**
   * Falhas de autenticação. O motivo da recusa de uma credencial (vencida, emissor errado,
   * audiência errada, assinatura inválida) nunca é detalhado no corpo: todos são {@code
   * auth.invalid_token}.
   *
   * <p>A {@link AuthenticationServiceException} tem outra natureza: a credencial nem pôde ser
   * conferida, em geral porque as chaves do provedor de identidade não puderam ser obtidas. Relatar
   * isso como 401 diria a um cliente com um token válido que o token é ruim; por isso é um 503.
   *
   * <p>Um login do navegador que falhou ({@link BrowserLoginFailedException}) não é nenhum dos
   * dois: é {@code auth.login_failed}, seja qual for a etapa que o recusou, ou 503 quando o
   * provedor de identidade não pôde ser alcançado para concluí-lo. Uma sessão do navegador que
   * chegou ao limite de inatividade ou ao limite absoluto ({@link BrowserSessionExpiredException})
   * é {@code auth.session_expired}.
   */
  @ExceptionHandler(AuthenticationException.class)
  ResponseEntity<Object> handleAuthenticationFailure(
      AuthenticationException failure, HttpServletRequest request) {
    PlatformError error =
        switch (failure) {
          case BrowserSessionExpiredException expired -> PlatformError.SESSION_EXPIRED;
          case BrowserLoginFailedException login ->
              login.isIdentityProviderUnavailable()
                  ? PlatformError.DEPENDENCY_UNAVAILABLE
                  : PlatformError.LOGIN_FAILED;
          case AuthenticationServiceException unavailable -> PlatformError.DEPENDENCY_UNAVAILABLE;
          case InsufficientAuthenticationException anonymous ->
              PlatformError.AUTHENTICATION_REQUIRED;
          case AuthenticationCredentialsNotFoundException anonymous ->
              PlatformError.AUTHENTICATION_REQUIRED;
          default -> PlatformError.INVALID_TOKEN;
        };
    return respond(problems.create(error, request), request, failure);
  }

  /**
   * Autorização recusada na borda HTTP ou pelo Spring Security dentro de um controller. Precisa
   * continuar explícito: sem ele, o tratador geral abaixo transformaria uma operação negada em 500.
   *
   * <p>Um token CSRF ausente ou errado é relatado à parte ({@code auth.csrf_rejected}): o cliente
   * no navegador se recupera lendo a sessão de novo, o que renova o token, enquanto uma operação
   * negada pela autorização não pode ser repetida.
   */
  @ExceptionHandler(AccessDeniedException.class)
  ResponseEntity<Object> handleAccessDenied(
      AccessDeniedException failure, HttpServletRequest request) {
    PlatformError error =
        failure instanceof CsrfException
            ? PlatformError.CSRF_REJECTED
            : PlatformError.ACCESS_DENIED;
    return respond(problems.create(error, request), request, failure);
  }

  /**
   * O corpo da requisição é maior do que a API aceita (SEC-02), percebido antes de a requisição
   * chegar a um controller (tamanho declarado) ou enquanto um conversor o lia. A resposta é a
   * mesma.
   */
  @ExceptionHandler(RequestBodyTooLargeException.class)
  ResponseEntity<Object> handleBodyTooLarge(
      RequestBodyTooLargeException failure, HttpServletRequest request) {
    return respond(problems.create(PlatformError.BODY_TOO_LARGE, request), request, failure);
  }

  /**
   * O cliente esgotou um limite de requisições (SEC-02, ADR-019). O {@code Retry-After} diz quantos
   * segundos esperar (RFC 9110, seção 10.2.3); quem espera esse tempo é admitido.
   */
  @ExceptionHandler(RequestRateLimitedException.class)
  ResponseEntity<Object> handleRateLimited(
      RequestRateLimitedException failure, HttpServletRequest request) {
    ProblemDetail problem = problems.create(PlatformError.RATE_LIMITED, request);
    problemLogger.record(problem, request, failure);
    passThroughIfCommitted(failure);
    HttpHeaders headers = new HttpHeaders();
    headers.set(HttpHeaders.RETRY_AFTER, Long.toString(failure.retryAfterSeconds()));
    return representation.of(problem, headers, request);
  }

  /**
   * O container não conseguiu decodificar os parâmetros da requisição: uma codificação percentual
   * inválida na query string, ou mais parâmetros do que ele aceita.
   *
   * <p>Este é o único ponto em que o tratador cita uma classe do container. A especificação de
   * Servlet só promete uma {@code IllegalStateException} nessa situação, que não se distingue de um
   * defeito, e o framework não a traduz. Sem este tratador, uma query string malformada seria
   * respondida, e registrada, como um erro do servidor que qualquer cliente provoca à vontade. A
   * mensagem não é publicada: ela repete o valor que não pôde ser decodificado.
   */
  @ExceptionHandler(InvalidParameterException.class)
  ResponseEntity<Object> handleUndecodableParameters(
      InvalidParameterException failure, HttpServletRequest request) {
    HttpStatusCode reported = HttpStatusCode.valueOf(failure.getErrorCode());
    ProblemDetail problem =
        reported.is4xxClientError() && reported.value() != 400
            ? problems.forStatus(reported, request)
            : problems.create(PlatformError.INVALID_PARAMETER, request);
    return respond(problem, request, failure);
  }

  /**
   * Uma dependência está inacessível ou sobrecarregada agora: o banco recusou uma conexão ou
   * demorou a dá-la, uma transação não pôde ser aberta, ou uma condição transitória (lock não
   * obtido, limite de tempo de um comando) interrompeu o trabalho. O cliente é orientado a repetir,
   * e pode: nada foi gravado. Quem garante isso é o executor de transações, que entrega a dúvida
   * com o tipo tratado logo abaixo (R-19). A causa, que pode conter SQL e nomes de servidores, vai
   * só para o log.
   *
   * <p>O registro da identidade no login é a única gravação que não passa pelo executor: cada
   * comando dele se confirma sozinho, e perder a resposta também chega aqui. Não há engano a
   * desfazer, porque registrar de novo encontra a mesma identidade, e entrar de novo é o que esta
   * resposta pede.
   *
   * <p>As outras exceções de acesso a dados não estão aqui de propósito. Uma violação de constraint
   * ou um erro de gramática que chegue a este ponto é defeito do código, e precisa aparecer como
   * 500.
   */
  @ExceptionHandler({
    DataAccessResourceFailureException.class,
    CannotCreateTransactionException.class,
    TransientDataAccessException.class
  })
  ResponseEntity<Object> handleDependencyUnavailable(
      Exception failure, HttpServletRequest request) {
    return respond(
        problems.create(PlatformError.DEPENDENCY_UNAVAILABLE, request), request, failure);
  }

  /**
   * A confirmação de uma gravação ficou sem resposta (R-19): a gravação pode existir. A resposta
   * tem o próprio código, e não é um {@code 503}, porque um {@code 503} convida a repetir, e
   * repetir sem conferir pode gravar duas vezes.
   */
  @ExceptionHandler(TransactionOutcomeUnknownException.class)
  ResponseEntity<Object> handleOutcomeUnknown(
      TransactionOutcomeUnknownException failure, HttpServletRequest request) {
    return respond(problems.create(PlatformError.OUTCOME_UNKNOWN, request), request, failure);
  }

  /**
   * O que não foi reconhecido acima é defeito. O cliente recebe um texto fixo e o identificador de
   * correlação; a exceção vai para o log com a pilha. O texto não diz nada sobre o que foi gravado,
   * porque um defeito pode acontecer depois de uma parte da operação estar confirmada, como na
   * compra.
   */
  @ExceptionHandler(Exception.class)
  ResponseEntity<Object> handleUnexpected(Exception failure, HttpServletRequest request) {
    return respond(problems.create(PlatformError.INTERNAL_ERROR, request), request, failure);
  }

  private ResponseEntity<Object> respond(
      ProblemDetail problem, HttpServletRequest request, Exception cause) {
    problemLogger.record(problem, request, cause);
    passThroughIfCommitted(cause);
    return representation.of(problem, HttpHeaders.EMPTY, request);
  }

  /**
   * Uma falha depois de a resposta ter começado (API-06): parte do corpo já foi enviada, e um
   * documento de erro só poderia ser colado a ela, o que deixaria o cliente com um JSON ilegível
   * que parece completo. A falha é registrada como qualquer outra (acima) e devolvida sem mudança:
   * lançar de novo a mesma exceção que o tratador recebeu é o jeito de dizer ao Spring MVC que ele
   * a recusou, e o Spring a entrega ao container, que fecha a conexão sem terminar o corpo. O
   * cliente percebe o truncamento.
   *
   * <p>Um cliente que desconecta nem chega a este tratador: o Spring MVC deixa com o container a
   * falha de escrever em uma conexão fechada, e nada é registrado nem contado como erro do servidor
   * (provado por {@code ResponseInterruptionIntegrationTest}).
   */
  private static void passThroughIfCommitted(Exception cause) {
    if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes
        && attributes.getResponse() != null
        && attributes.getResponse().isCommitted()) {
      throw GlobalProblemHandler.<RuntimeException>unchecked(cause);
    }
  }

  // Lança de novo uma exceção verificada sem embrulhá-la: o Spring só reconhece a recusa do
  // tratador quando recebe de volta o objeto original.
  @SuppressWarnings("unchecked")
  private static <T extends Throwable> T unchecked(Throwable failure) throws T {
    throw (T) failure;
  }

  // Percorre a cadeia de causas: o conversor e o leitor de JSON embrulham, cada um, a falha da
  // leitura.
  private static boolean isBodyTooLarge(Throwable failure) {
    for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
      if (cause instanceof RequestBodyTooLargeException) {
        return true;
      }
    }
    return false;
  }

  /** Erros de campo e de objeto de um corpo validado. */
  private static List<ProblemViolation> violationsOf(MethodArgumentNotValidException invalid) {
    List<ProblemViolation> violations = new ArrayList<>();
    for (ObjectError error : invalid.getBindingResult().getAllErrors()) {
      violations.add(violationOf(error, null));
    }
    return violations;
  }

  /**
   * Erros de parâmetros validados de um método. Um parâmetro é um conjunto de campos (e os erros
   * citam o campo) ou um valor único (e os erros são atribuídos ao próprio parâmetro).
   */
  private static List<ProblemViolation> violationsOf(HandlerMethodValidationException invalid) {
    List<ProblemViolation> violations = new ArrayList<>();
    for (ParameterValidationResult result : invalid.getParameterValidationResults()) {
      if (result instanceof ParameterErrors fieldErrors) {
        fieldErrors.getAllErrors().forEach(error -> violations.add(violationOf(error, null)));
      } else {
        String parameter = result.getMethodParameter().getParameterName();
        for (MessageSourceResolvable error : result.getResolvableErrors()) {
          violations.add(violationOf(error, parameter));
        }
      }
    }
    return violations;
  }

  /**
   * Converte um erro de validação.
   *
   * <p>Dois tipos de erro chegam aqui, e só um deles traz uma mensagem que pode ser publicada:
   *
   * <ul>
   *   <li>a violação de uma constraint, cuja mensagem foi escrita por quem a declarou;
   *   <li>uma falha de conversão (o texto enviado não pôde virar o tipo do campo), cuja mensagem é
   *       gerada pelo framework e repete o valor recusado e os tipos Java envolvidos. Ela é trocada
   *       por um texto fixo.
   * </ul>
   *
   * <p>{@code FieldError.getRejectedValue()} nunca é lido.
   */
  private static ProblemViolation violationOf(MessageSourceResolvable error, String parameter) {
    if (error instanceof FieldError fieldError && fieldError.isBindingFailure()) {
      return invalidFormat(fieldError.getField());
    }
    String field = error instanceof FieldError fieldError ? fieldError.getField() : parameter;
    String[] codes = error.getCodes();
    // O Spring ordena os códigos do mais específico para o menos; o último é o nome da regra, sem
    // mais nada.
    String rule = codes == null || codes.length == 0 ? "invalid" : codes[codes.length - 1];
    String message = error.getDefaultMessage() == null ? "is invalid" : error.getDefaultMessage();
    return new ProblemViolation(field, rule, message);
  }

  /** Violação de um valor que não pôde ser convertido para o tipo esperado. */
  private static ProblemViolation invalidFormat(String field) {
    return new ProblemViolation(field, "typeMismatch", "has an invalid format");
  }
}
