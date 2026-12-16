package com.charles.lolresults.web;

import com.charles.lolresults.leaguepedia.LeaguepediaUnavailableException;
import jakarta.persistence.EntityNotFoundException;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

/**
 * Erreurs renvoyees au client sous la forme {"error": "message lisible"}, avec un code HTTP qui
 * dit ce qui s'est passe : jamais de trace ni de detail interne (requete SQL, classe Java...).
 * Chaque erreur est tracee cote serveur avec l'appel concerne (methode, URL, parametres) :
 * en WARN pour une erreur attendue, en ERROR (avec la trace) pour une panne.
 */
@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger LOG = LoggerFactory.getLogger(ApiExceptionHandler.class);
    private static final String ERROR = "error";

    @ExceptionHandler(EntityNotFoundException.class)
    public ResponseEntity<Map<String, String>> handleNotFound(EntityNotFoundException ex, HttpServletRequest request) {
        return expected(HttpStatus.NOT_FOUND, ex.getMessage(), request);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> handleBadRequest(
            IllegalArgumentException ex, HttpServletRequest request) {
        return expected(HttpStatus.BAD_REQUEST, ex.getMessage(), request);
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<Map<String, String>> handleConflict(IllegalStateException ex, HttpServletRequest request) {
        return expected(HttpStatus.CONFLICT, ex.getMessage(), request);
    }

    /** Corps invalide (@Valid) : la liste des champs refuses, plutot qu'un 400 sans explication. */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, String>> handleInvalidBody(
            MethodArgumentNotValidException ex, HttpServletRequest request) {
        String fields = ex.getBindingResult().getFieldErrors().stream()
                .map(e -> e.getField() + " " + e.getDefaultMessage())
                .sorted()
                .collect(Collectors.joining(", "));
        return expected(HttpStatus.BAD_REQUEST, "Donnees invalides : " + fields, request);
    }

    /** JSON mal forme, valeur d'enumeration inconnue, date illisible... */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, String>> handleUnreadableBody(
            HttpMessageNotReadableException ex, HttpServletRequest request) {
        LOG.debug("Corps illisible", ex);
        return expected(
                HttpStatus.BAD_REQUEST, "Corps de la requete illisible (JSON mal forme ou valeur inconnue)", request);
    }

    /** Ex : /api/teams/abc ou ?status=INCONNU. */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<Map<String, String>> handleTypeMismatch(
            MethodArgumentTypeMismatchException ex, HttpServletRequest request) {
        return expected(
                HttpStatus.BAD_REQUEST, "Valeur invalide pour " + ex.getName() + " : " + ex.getValue(), request);
    }

    @ExceptionHandler({MissingServletRequestParameterException.class, MissingServletRequestPartException.class})
    public ResponseEntity<Map<String, String>> handleMissingParameter(Exception ex, HttpServletRequest request) {
        return expected(HttpStatus.BAD_REQUEST, "Parametre manquant : " + ex.getMessage(), request);
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<Map<String, String>> handleUploadTooLarge(
            MaxUploadSizeExceededException ex, HttpServletRequest request) {
        return expected(HttpStatus.PAYLOAD_TOO_LARGE, "Fichier trop volumineux", request);
    }

    /**
     * Contrainte de la base violee : suppression d'une equipe qui a encore des matchs, code en
     * double... Le detail (nom de la contrainte, SQL) reste dans les logs.
     */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<Map<String, String>> handleIntegrityViolation(
            DataIntegrityViolationException ex, HttpServletRequest request) {
        LOG.warn(
                "{} : contrainte de la base violee : {}",
                describe(request),
                NestedExceptionUtils.getMostSpecificCause(ex).getMessage());
        return body(
                HttpStatus.CONFLICT,
                "Operation impossible : elle entre en conflit avec des donnees existantes "
                        + "(element encore utilise ailleurs, ou deja present)");
    }

    /** Base injoignable (arretee, reseau coupe, delai de connexion depasse). */
    @ExceptionHandler({DataAccessResourceFailureException.class, CannotCreateTransactionException.class})
    public ResponseEntity<Map<String, String>> handleDatabaseUnavailable(Exception ex, HttpServletRequest request) {
        LOG.error("{} : base de donnees indisponible", describe(request), ex);
        return body(HttpStatus.SERVICE_UNAVAILABLE, "Base de donnees indisponible : reessaie dans quelques instants.");
    }

    @ExceptionHandler(LeaguepediaUnavailableException.class)
    public ResponseEntity<Map<String, String>> handleLeaguepediaUnavailable(
            LeaguepediaUnavailableException ex, HttpServletRequest request) {
        LOG.warn("{} : {}", describe(request), ex.getMessage());
        return body(HttpStatus.SERVICE_UNAVAILABLE, ex.getMessage() + " : reessaie dans quelques minutes.");
    }

    /**
     * Le reste. Les erreurs que Spring sait deja qualifier (URL inconnue, methode non supportee...)
     * gardent leur code ; tout autre cas est une panne : 500 avec un message generique.
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, String>> handleUnexpected(Exception ex, HttpServletRequest request) {
        if (ex instanceof ErrorResponse errorResponse) {
            HttpStatusCode status = errorResponse.getStatusCode();
            String detail = errorResponse.getBody().getDetail();
            return expected(status, detail != null ? detail : "Requete refusee", request);
        }
        LOG.error("{} : erreur inattendue", describe(request), ex);
        return body(
                HttpStatus.INTERNAL_SERVER_ERROR,
                "Erreur interne du serveur : l'erreur a ete enregistree dans les logs.");
    }

    private static ResponseEntity<Map<String, String>> expected(
            HttpStatusCode status, String message, HttpServletRequest request) {
        LOG.warn("{} -> {} : {}", describe(request), status.value(), message);
        return body(status, message);
    }

    private static ResponseEntity<Map<String, String>> body(HttpStatusCode status, String message) {
        return ResponseEntity.status(status).body(Map.of(ERROR, message != null ? message : "Erreur"));
    }

    /** "GET /api/matches?competitionId=3" : l'appel concerne, pour les logs. */
    static String describe(HttpServletRequest request) {
        String query = request.getQueryString();
        return request.getMethod() + " " + request.getRequestURI() + (query != null ? "?" + query : "");
    }
}
