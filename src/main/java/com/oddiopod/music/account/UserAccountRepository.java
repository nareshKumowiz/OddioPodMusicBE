package com.oddiopod.music.account;

import org.springframework.data.jpa.repository.JpaRepository;

public interface UserAccountRepository extends JpaRepository<UserAccount, String> {

	boolean existsByEmailIgnoreCase(String email);

}
