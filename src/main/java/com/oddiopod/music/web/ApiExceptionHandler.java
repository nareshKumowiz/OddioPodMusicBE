package com.oddiopod.music.web;

import com.oddiopod.music.storage.InvalidFileNameException;
import com.oddiopod.music.storage.MusicFileNotFoundException;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Turns storage errors into problem+json responses. */
@RestControllerAdvice
public class ApiExceptionHandler {

	@ExceptionHandler(MusicFileNotFoundException.class)
	ProblemDetail notFound(MusicFileNotFoundException ex) {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, ex.getMessage());
		problem.setTitle("Music file not found");
		return problem;
	}

	@ExceptionHandler(InvalidFileNameException.class)
	ProblemDetail invalidName(InvalidFileNameException ex) {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, ex.getMessage());
		problem.setTitle("Invalid file name");
		return problem;
	}

}
