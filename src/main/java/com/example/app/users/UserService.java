package com.example.app.users;

import com.example.app.common.PageResponse;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserService {

    private final UserRepository users;

    public UserService(UserRepository users) {
        this.users = users;
    }

    /** Empty when the email is already taken. */
    public Optional<User> create(String email, String name, String passwordHash, Role role) {
        if (users.existsByEmail(email)) {
            return Optional.empty();
        }
        try {
            return Optional.of(users.saveAndFlush(new User(email, name, passwordHash, role)));
        } catch (DataIntegrityViolationException raceWithAnotherSignUp) {
            return Optional.empty();
        }
    }

    public Optional<User> findById(UUID id) {
        return users.findById(id);
    }

    public Optional<User> findByEmail(String email) {
        return users.findByEmail(email);
    }

    @Transactional
    public Optional<User> rename(UUID id, String name) {
        return users.findById(id).map(user -> {
            user.setName(name);
            return users.saveAndFlush(user);
        });
    }

    public PageResponse<UserResponse> list(int page, int limit) {
        Sort newestFirst = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));
        return PageResponse.of(users.findAll(PageRequest.of(page - 1, limit, newestFirst)), UserResponse::of);
    }
}
