package com.eatzy.auth.controller;

import com.eatzy.auth.domain.User;
import com.eatzy.auth.domain.req.ReqLoginDTO;
import com.eatzy.auth.domain.res.ResLoginDTO;
import com.eatzy.auth.domain.res.user.ResCreateUserDTO;
import com.eatzy.auth.mapper.UserMapper;
import com.eatzy.auth.service.UserService;
import com.eatzy.auth.util.SecurityUtil;
import com.eatzy.common.annotation.ApiMessage;
import com.eatzy.common.exception.IdInvalidException;
import com.eatzy.common.util.SecurityUtils;

import jakarta.validation.Valid;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.authentication.builders.AuthenticationManagerBuilder;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import com.eatzy.auth.util.RefreshCookies;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class AuthController {

    private final AuthenticationManagerBuilder authenticationManagerBuilder;
    private final SecurityUtil securityUtil;
    private final UserService userService;
    private final UserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final com.eatzy.auth.service.RegistrationService registration;
    private final com.eatzy.auth.service.AccountSessionService sessions;
    private final com.eatzy.auth.service.AuthAdmissionService admission;
    private final com.eatzy.auth.service.AuthResponseSnapshot responses;

    @Value("${foodDelivery.jwt.refresh-token-validity-in-seconds}")
    private long refreshTokenExpiration;

    public AuthController(
            AuthenticationManagerBuilder authenticationManagerBuilder,
            SecurityUtil securityUtil,
            UserService userService,
            UserMapper userMapper,
            PasswordEncoder passwordEncoder,
            com.eatzy.auth.service.RegistrationService registration,
            com.eatzy.auth.service.AccountSessionService sessions,
            com.eatzy.auth.service.AuthAdmissionService admission,
            com.eatzy.auth.service.AuthResponseSnapshot responses) {
        this.authenticationManagerBuilder = authenticationManagerBuilder;
        this.securityUtil = securityUtil;
        this.userService = userService;
        this.userMapper = userMapper;
        this.passwordEncoder = passwordEncoder;
        this.registration = registration;
        this.sessions = sessions;
        this.admission = admission;
        this.responses = responses;
    }

    @PostMapping("/auth/login")
    @ApiMessage("User login")
    public ResponseEntity<ResLoginDTO> login(@Valid @RequestBody ReqLoginDTO loginDTO,
            @RequestHeader(name = RefreshCookies.APP_HEADER, required = false) String app)
            throws IdInvalidException {
        String cookieName = RefreshCookies.name(app);
        admission.requireIdentity(
                com.eatzy.auth.service.AuthAdmissionService.Action.LOGIN, loginDTO.getUsername());
        UsernamePasswordAuthenticationToken authenticationToken =
                new UsernamePasswordAuthenticationToken(
                        loginDTO.getUsername(), loginDTO.getPassword());

        Authentication authentication =
                authenticationManagerBuilder.getObject().authenticate(authenticationToken);

        SecurityContextHolder.getContext().setAuthentication(authentication);

        ResLoginDTO resLoginDTO = new ResLoginDTO();
        User currentUserDB = this.userService.handleGetUserByUsername(loginDTO.getUsername());
        if (currentUserDB == null
                || currentUserDB.isAccountBlocked()
                || currentUserDB.getRole() == null
                || !currentUserDB.getRole().isActive())
            throw new IdInvalidException("An active account and role are required");
        if (currentUserDB != null) {
            if (currentUserDB.getIsActive() == null || !currentUserDB.getIsActive()) {
                throw new IdInvalidException(
                        "This account is not active yet. Please check your email for the code.");
            }

            ResLoginDTO.UserLogin userLogin = responses.create(currentUserDB);
            resLoginDTO.setUser(userLogin);
        }

        String refresh_token =
                this.securityUtil.createRefreshToken(authentication.getName(), resLoginDTO);
        String sessionId = sessions.open(authentication.getName(), refresh_token);
        if (sessionId == null) {
            throw new IdInvalidException("User session could not be created");
        }
        String access_token =
                this.securityUtil.createAccessToken(
                        authentication.getName(), resLoginDTO, sessionId);
        resLoginDTO.setAccessToken(access_token);

        ResponseCookie resCookies =
                ResponseCookie.from(cookieName, refresh_token)
                        .httpOnly(true)
                        .secure(true)
                        .path("/")
                        .maxAge(refreshTokenExpiration)
                        .build();

        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, resCookies.toString())
                .body(resLoginDTO);
    }

    @GetMapping("/auth/account")
    @ApiMessage("fetch account")
    public ResponseEntity<ResLoginDTO.UserGetAccount> getAccount() {
        String email = SecurityUtils.getCurrentUserLogin().orElse("");
        ResLoginDTO resLoginDTO = new ResLoginDTO();
        ResLoginDTO.UserGetAccount userGetAccount = resLoginDTO.new UserGetAccount();
        userGetAccount.setUser(responses.currentAccount(email));
        return ResponseEntity.ok(userGetAccount);
    }

    @GetMapping("/auth/refresh")
    @ApiMessage("Get user by refresh token")
    public ResponseEntity<ResLoginDTO> getRefreshToken(
            HttpServletRequest request,
            @RequestHeader(name = RefreshCookies.APP_HEADER, required = false) String app)
            throws IdInvalidException {
        String cookieName = RefreshCookies.name(app);
        String refresh_token = RefreshCookies.read(request, app);

        Jwt decodedToken = this.securityUtil.checkValidRefreshToken(refresh_token);
        String email = decodedToken.getSubject();

        User currentUser = this.userService.handleGetUserByUsername(email);
        if (currentUser == null) {
            throw new IdInvalidException("This account does not exist");
        }

        if (!Boolean.TRUE.equals(currentUser.getIsActive())
                || currentUser.isAccountBlocked()
                || currentUser.getRole() == null
                || !currentUser.getRole().isActive()) {
            throw new IdInvalidException("User account is inactive");
        }

        if (currentUser.getRefreshToken() == null
                || !currentUser.getRefreshToken().equals(refresh_token)) {
            throw new IdInvalidException("Please log in again");
        }

        ResLoginDTO resLoginDTO = new ResLoginDTO();
        ResLoginDTO.UserLogin userLogin = responses.create(currentUser);
        resLoginDTO.setUser(userLogin);

        if (currentUser.getSessionId() == null)
            throw new IdInvalidException("Session expired; sign in again");
        String access_token =
                this.securityUtil.createAccessToken(email, resLoginDTO, currentUser.getSessionId());
        resLoginDTO.setAccessToken(access_token);

        String new_refresh_token = this.securityUtil.createRefreshToken(email, resLoginDTO);
        if (!this.userService.rotateRefreshToken(
                currentUser.getId(), refresh_token, new_refresh_token)) {
            throw new IdInvalidException("Refresh token is no longer valid");
        }

        ResponseCookie resCookies =
                ResponseCookie.from(cookieName, new_refresh_token)
                        .httpOnly(true)
                        .secure(true)
                        .path("/")
                        .maxAge(refreshTokenExpiration)
                        .build();

        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, resCookies.toString())
                .body(resLoginDTO);
    }

    @PostMapping("/auth/logout")
    @ApiMessage("User logout")
    public ResponseEntity<Void> logout(
            @RequestHeader(name = RefreshCookies.APP_HEADER, required = false) String app)
            throws IdInvalidException {
        String cookieName = RefreshCookies.name(app);
        String email =
                SecurityUtils.getCurrentUserLogin().isPresent()
                        ? SecurityUtils.getCurrentUserLogin().get()
                        : "";
        if (email.equals("")) {
            throw new IdInvalidException("Please log in again");
        }

        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (!(authentication
                instanceof
                org.springframework.security.oauth2.server.resource.authentication
                        .JwtAuthenticationToken
                jwt)) throw new IdInvalidException("Please log in again");
        sessions.revoke(email, jwt.getToken().getClaimAsString("session_id"));

        ResponseCookie deleteSpringCookie =
                ResponseCookie.from(cookieName, null)
                        .httpOnly(true)
                        .secure(true)
                        .path("/")
                        .maxAge(0)
                        .build();

        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, deleteSpringCookie.toString())
                .body(null);
    }

    @PostMapping("/auth/register")
    @ApiMessage("User registration")
    public ResponseEntity<ResCreateUserDTO> createNewUser(@Valid @RequestBody User user)
            throws IdInvalidException {
        admission.requireIdentity(
                com.eatzy.auth.service.AuthAdmissionService.Action.REGISTER, user.getEmail());
        boolean isEmailExist = this.userService.checkEmailExists(user.getEmail());
        if (isEmailExist) {
            throw new IdInvalidException("Email already exists: " + user.getEmail());
        }
        String encodedPassword = this.passwordEncoder.encode(user.getPassword());
        user.setPassword(encodedPassword);

        User savedUser = this.registration.register(user);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(this.userMapper.convertToResCreateUserDTO(savedUser));
    }

    /** Of somebody who wants to work with Eatzy: the rest follows after signing in. */
    public record PartnerRegistration(
            @jakarta.validation.constraints.NotBlank(message = "Enter your email address")
                    @jakarta.validation.constraints.Email(message = "Enter a valid email address")
                    String email,
            @jakarta.validation.constraints.NotBlank(message = "Enter a password") String password,
            String name,
            String phoneNumber) {}

    @PostMapping("/auth/register/driver")
    @ApiMessage("Driver registration")
    public ResponseEntity<ResCreateUserDTO> registerDriver(
            @Valid @RequestBody PartnerRegistration request) throws IdInvalidException {
        return created(this.registration.registerDriver(newPartner(request)));
    }

    @PostMapping("/auth/register/restaurant")
    @ApiMessage("Restaurant owner registration")
    public ResponseEntity<ResCreateUserDTO> registerRestaurantOwner(
            @Valid @RequestBody PartnerRegistration request) throws IdInvalidException {
        return created(this.registration.registerRestaurantOwner(newPartner(request)));
    }

    private ResponseEntity<ResCreateUserDTO> created(User user) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(this.userMapper.convertToResCreateUserDTO(user));
    }

    private User newPartner(PartnerRegistration request) throws IdInvalidException {
        String email = request.email().trim();
        admission.requireIdentity(
                com.eatzy.auth.service.AuthAdmissionService.Action.REGISTER, email);
        com.eatzy.auth.service.PasswordService.requireUsable(request.password());
        if (this.userService.checkEmailExists(email))
            throw new IdInvalidException("Email already exists: " + email);
        String name = request.name() == null ? "" : request.name().trim();
        return User.builder()
                .email(email)
                // The application asks for the full name later on
                .name(name.isEmpty() ? email.substring(0, email.indexOf('@')) : name)
                .phoneNumber(request.phoneNumber())
                .password(this.passwordEncoder.encode(request.password()))
                .build();
    }
}
