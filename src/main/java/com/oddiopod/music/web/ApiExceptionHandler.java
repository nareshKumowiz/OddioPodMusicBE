package com.oddiopod.music.web;

import com.oddiopod.music.account.EmailAlreadyRegisteredException;
import com.oddiopod.music.account.UserNotFoundException;
import com.oddiopod.music.auth.SignInException;
import com.oddiopod.music.claim.ClaimTokenRejectedException;
import com.oddiopod.music.device.DeviceAlreadyRegisteredException;
import com.oddiopod.music.device.UserAlreadyHasDeviceException;
import com.oddiopod.music.pki.InvalidCsrException;
import com.oddiopod.music.storage.InvalidFileNameException;
import com.oddiopod.music.storage.MusicFileNotFoundException;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Turns API errors into problem+json responses. */
@RestControllerAdvice
public class ApiExceptionHandler {

	@ExceptionHandler(MusicFileNotFoundException.class)
	ProblemDetail notFound(MusicFileNotFoundException ex) {
		return problem(HttpStatus.NOT_FOUND, "Music file not found", ex.getMessage());
	}

	@ExceptionHandler(InvalidFileNameException.class)
	ProblemDetail invalidName(InvalidFileNameException ex) {
		return problem(HttpStatus.BAD_REQUEST, "Invalid file name", ex.getMessage());
	}

	@ExceptionHandler(UserNotFoundException.class)
	ProblemDetail userNotFound(UserNotFoundException ex) {
		return problem(HttpStatus.NOT_FOUND, "User not found", ex.getMessage());
	}

	@ExceptionHandler(EmailAlreadyRegisteredException.class)
	ProblemDetail emailTaken(EmailAlreadyRegisteredException ex) {
		return problem(HttpStatus.CONFLICT, "Email already registered", ex.getMessage());
	}

	@ExceptionHandler(SignInException.class)
	ProblemDetail signInFailed(SignInException ex) {
		return problem(ex.getStatus(), ex.getTitle(), ex.getMessage());
	}

	@ExceptionHandler(ClaimTokenRejectedException.class)
	ProblemDetail claimTokenRejected(ClaimTokenRejectedException ex) {
		ProblemDetail problem = problem(HttpStatus.FORBIDDEN, "Claim token rejected", ex.getMessage());
		problem.setProperty("reason", ex.getReason());
		return problem;
	}

	@ExceptionHandler(InvalidCsrException.class)
	ProblemDetail invalidCsr(InvalidCsrException ex) {
		return problem(HttpStatus.BAD_REQUEST, "Invalid CSR", ex.getMessage());
	}

	@ExceptionHandler(DeviceAlreadyRegisteredException.class)
	ProblemDetail deviceRegistered(DeviceAlreadyRegisteredException ex) {
		return problem(HttpStatus.CONFLICT, "Device already registered", ex.getMessage());
	}

	@ExceptionHandler(UserAlreadyHasDeviceException.class)
	ProblemDetail userHasDevice(UserAlreadyHasDeviceException ex) {
		return problem(HttpStatus.CONFLICT, "User already has a device", ex.getMessage());
	}

	/** Two requests raced to create the same row (same device, owner or email). */
	@ExceptionHandler(DataIntegrityViolationException.class)
	ProblemDetail conflict(DataIntegrityViolationException ex) {
		return problem(HttpStatus.CONFLICT, "Conflict", "The request conflicts with a record that already exists.");
	}

	private static ProblemDetail problem(HttpStatus status, String title, String detail) {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
		problem.setTitle(title);
		return problem;
	}

}
