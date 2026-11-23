package com.docuMind.backend.exception;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.security.access.AccessDeniedException;

import com.fasterxml.jackson.databind.exc.InvalidFormatException;

@RestControllerAdvice
public class GlobalExceptionHandler {

    // handling the custom exception we made
    @ExceptionHandler(UserNotFoundException.class)
    public ResponseEntity<ErrorFormat> handleUserNotFoundException(
        UserNotFoundException ex, WebRequest request) {

    ErrorFormat errorFormat = new ErrorFormat(
            LocalDateTime.now(),
            ex.getMessage(),
            request.getDescription(false)
    );
    return new ResponseEntity<>(errorFormat, HttpStatus.NOT_FOUND);
}
    //handling standard java expcetion
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ErrorFormat> handleIllegalArgumentException(
        IllegalArgumentException ex, WebRequest request)
        {
            ErrorFormat errorFormat = new ErrorFormat(
                LocalDateTime.now(),
                ex.getMessage(),
                request.getDescription(false)
            );
            return new ResponseEntity<>(errorFormat, HttpStatus.BAD_REQUEST);
        }


    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorFormat> handleMethodArgumentNotValidException(
        MethodArgumentNotValidException ex, WebRequest request)
    {
        Map<String, String> errorResults = ex.getBindingResult()
                .getFieldErrors()
                .stream()
                    .collect(Collectors.toMap(
                FieldError::getField,
                FieldError::getDefaultMessage
        ));
        ErrorFormat errorFormat = new ErrorFormat(
            LocalDateTime.now(),
            "validation failed",
            request.getDescription(false),
            errorResults
        );
        return new ResponseEntity<>(errorFormat, HttpStatus.BAD_REQUEST);
    }

    @ExceptionHandler(NotFoundException.class)
    public ResponseEntity<ErrorFormat> handleNotFound(NotFoundException ex, WebRequest request)
    {
        ErrorFormat errorFormat = new ErrorFormat(LocalDateTime.now(), ex.getMessage(), request.getDescription(false));
        return new ResponseEntity<>(errorFormat, HttpStatus.NOT_FOUND);
    }

    // a file that doesn't exist, or belongs to another formation: the same 404
    @ExceptionHandler(FileNotFoundException.class)
    public ResponseEntity<ErrorFormat> handleFileNotFound(FileNotFoundException ex, WebRequest request)
    {
        ErrorFormat errorFormat = new ErrorFormat(LocalDateTime.now(), ex.getMessage(), request.getDescription(false));
        return new ResponseEntity<>(errorFormat, HttpStatus.NOT_FOUND);
    }

    @ExceptionHandler(FileNotSupportedException.class)
    public ResponseEntity<ErrorFormat> handleFileNotsupportedException(
        FileNotSupportedException ex, WebRequest request
    )
    {
        ErrorFormat errorFormat = new ErrorFormat(
            LocalDateTime.now(),
            ex.getMessage(),
            request.getDescription(false)
        );
        return new ResponseEntity<>(errorFormat, HttpStatus.BAD_REQUEST);
    }

    @ExceptionHandler(SessionExpiredException.class)
    public ResponseEntity<ErrorFormat> handleSessionExpiredException(SessionExpiredException ex,
        WebRequest request)
    {
        ErrorFormat errorFormat = new ErrorFormat(
            LocalDateTime.now(),
            ex.getMessage(),
            request.getDescription(false));
        // 401, so the web app's apiClient knows to refresh the access token and retry
        return new ResponseEntity<>(errorFormat, HttpStatus.UNAUTHORIZED);
    }

    @ExceptionHandler(TooManyRequestsException.class)
    public ResponseEntity<ErrorFormat> handleTooManyRequests(TooManyRequestsException ex, WebRequest request)
    {
        ErrorFormat errorFormat = new ErrorFormat(LocalDateTime.now(), ex.getMessage(), request.getDescription(false));
        return new ResponseEntity<>(errorFormat, HttpStatus.TOO_MANY_REQUESTS);
    }

    @ExceptionHandler(NoChunksException.class)
    public ResponseEntity<ErrorFormat> handleNoChunksException(NoChunksException ex,
        WebRequest request)
    {
        ErrorFormat errorFormat = new ErrorFormat(
            LocalDateTime.now(),
            ex.getMessage(),
            request.getDescription(false));
        return new ResponseEntity<>(errorFormat, HttpStatus.NOT_FOUND);
    }

    @ExceptionHandler(NoAiResultException.class)
    public ResponseEntity<ErrorFormat> handleNoAiResultException(NoAiResultException ex,
        WebRequest request)
    {
        ErrorFormat errorFormat = new ErrorFormat(
            LocalDateTime.now(),
            ex.getMessage(),
            request.getDescription(false));
        return new ResponseEntity<>(errorFormat, HttpStatus.BAD_GATEWAY);
    }

    // a team change that conflicts: the technician is in another team, the e-mail is already used
    @ExceptionHandler(ConflictException.class)
    public ResponseEntity<ErrorFormat> handleConflictException(ConflictException ex, WebRequest request)
    {
        ErrorFormat errorFormat = new ErrorFormat(
            LocalDateTime.now(),
            ex.getMessage(),
            request.getDescription(false));
        return new ResponseEntity<>(errorFormat, HttpStatus.CONFLICT);
    }












    // a login link that can't sign anyone in (unknown, expired, revoked)
    @ExceptionHandler(InvalidLoginLinkException.class)
    public ResponseEntity<ErrorFormat> handleInvalidLoginLinkException(InvalidLoginLinkException ex,
        WebRequest request)
    {
        ErrorFormat errorFormat = new ErrorFormat(
            LocalDateTime.now(),
            ex.getMessage(),
            request.getDescription(false));
        return new ResponseEntity<>(errorFormat, HttpStatus.UNAUTHORIZED);
    }

    // a registration endpoint received a role it doesn't handle
    @ExceptionHandler(InvalidRoleException.class)
    public ResponseEntity<ErrorFormat> handleInvalidRoleException(InvalidRoleException ex,
        WebRequest request)
    {
        ErrorFormat errorFormat = new ErrorFormat(
            LocalDateTime.now(),
            ex.getMessage(),
            request.getDescription(false));
        return new ResponseEntity<>(errorFormat, HttpStatus.BAD_REQUEST);
    }

        // @PreAuthorize refused the call (e.g. a technician calling an admin endpoint)
    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ErrorFormat> handleAccessDeniedException(AccessDeniedException ex,
        WebRequest request)
    {
        ErrorFormat errorFormat = new ErrorFormat(
            LocalDateTime.now(),
            "Access denied",
            request.getDescription(false));
        return new ResponseEntity<>(errorFormat, HttpStatus.FORBIDDEN);
    }







    // the JSON body can't be read : broken JSON, unknown enum value ("taskType": "CORRECTI"),
    // wrong date format ("dueDate": "24-10-2026")...
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorFormat> handleHttpMessageNotReadableException(HttpMessageNotReadableException ex,
        WebRequest request)
    {
        String message = "malformed request body";
        if (ex.getCause() instanceof InvalidFormatException invalid && !invalid.getPath().isEmpty())
        {
            String field = invalid.getPath().get(invalid.getPath().size() - 1).getFieldName();
            message = field + ": '" + invalid.getValue() + "' is not valid";
            Class<?> target = invalid.getTargetType();
            if (target != null && target.isEnum())
                message += ". Accepted values: " + Arrays.toString(target.getEnumConstants());
        }
        ErrorFormat errorFormat = new ErrorFormat(
            LocalDateTime.now(),
            message,
            request.getDescription(false));
        return new ResponseEntity<>(errorFormat, HttpStatus.BAD_REQUEST);
    }








    // a missing form field or upload part (POST /api/v1/exams without its file, for instance)
    @ExceptionHandler({ ServletRequestBindingException.class, MissingServletRequestPartException.class })
    public ResponseEntity<ErrorFormat> handleMissingField(Exception ex, WebRequest request)
    {
        String name = ex instanceof MissingServletRequestPartException part ? part.getRequestPartName()
            : ex instanceof MissingServletRequestParameterException param ? param.getParameterName() : null;
        String message = name == null ? "Requête incomplète." : "Champ manquant : " + name + ".";
        return new ResponseEntity<>(new ErrorFormat(LocalDateTime.now(), message, request.getDescription(false)),
            HttpStatus.BAD_REQUEST);
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ErrorFormat> handleTooLarge(MaxUploadSizeExceededException ex, WebRequest request)
    {
        return new ResponseEntity<>(new ErrorFormat(LocalDateTime.now(), "Le fichier dépasse la taille maximale (20 Mo).",
            request.getDescription(false)), HttpStatus.PAYLOAD_TOO_LARGE);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorFormat> handleException(
        Exception ex, WebRequest request)
    {
        ErrorFormat errorFormat = new ErrorFormat(
             LocalDateTime.now(),
             ex.getMessage(),
             request.getDescription(false)
        );
        return new ResponseEntity<>(errorFormat, HttpStatus.INTERNAL_SERVER_ERROR);
    }

}