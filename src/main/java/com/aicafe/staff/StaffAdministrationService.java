package com.aicafe.staff;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
@Service
public class StaffAdministrationService {
 private static final long MANAGER_GUARD_LOCK = 4706065820937481544L;
 private final StaffUserRepository users; private final PasswordEncoder encoder; private final JdbcTemplate jdbc;
 public StaffAdministrationService(StaffUserRepository users,PasswordEncoder encoder,JdbcTemplate jdbc){this.users=users;this.encoder=encoder;this.jdbc=jdbc;}
 @Transactional(readOnly=true) public List<StaffUser> list(){return users.findAll(org.springframework.data.domain.Sort.by("username"));}
 @Transactional public StaffUser create(String suppliedUsername,String rawPassword,StaffRole role){
  String username=suppliedUsername.toLowerCase(Locale.ROOT);
  if(rawPassword.getBytes(StandardCharsets.UTF_8).length>72) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Password is too long");
  if(users.existsByUsernameIgnoreCase(username)) throw new ResponseStatusException(HttpStatus.CONFLICT,"Username is already in use");
  try{return users.saveAndFlush(new StaffUser(username,encoder.encode(rawPassword),role));}
  catch(DataIntegrityViolationException ex){throw new ResponseStatusException(HttpStatus.CONFLICT,"Username is already in use");}
 }
 @Transactional public StaffUser setActive(UUID id,boolean active,String actor){
  jdbc.execute("SELECT pg_advisory_xact_lock(" + MANAGER_GUARD_LOCK + ")");
  StaffUser target=users.findById(id).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Staff account not found"));
  if(!active&&target.getUsername().equalsIgnoreCase(actor)) throw new ResponseStatusException(HttpStatus.CONFLICT,"You cannot deactivate your own account");
  if(!active&&target.isActive()&&target.getRole()==StaffRole.MANAGER&&users.countByRoleAndActiveTrue(StaffRole.MANAGER)<=1)
   throw new ResponseStatusException(HttpStatus.CONFLICT,"At least one active Manager must remain");
  target.setActive(active); return users.save(target);
 }
 @Transactional public StaffUser setRole(UUID id,StaffRole role,String actor){
  jdbc.execute("SELECT pg_advisory_xact_lock(" + MANAGER_GUARD_LOCK + ")");
  StaffUser target=users.findById(id).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Staff account not found"));
  if(target.getRole()==StaffRole.MANAGER&&role!=StaffRole.MANAGER&&target.isActive()&&users.countByRoleAndActiveTrue(StaffRole.MANAGER)<=1)
   throw new ResponseStatusException(HttpStatus.CONFLICT,"At least one active Manager must remain");
  if(target.getUsername().equalsIgnoreCase(actor)&&role!=StaffRole.MANAGER)
   throw new ResponseStatusException(HttpStatus.CONFLICT,"You cannot remove your own Manager role");
  target.setRole(role); return users.save(target);
 }
}