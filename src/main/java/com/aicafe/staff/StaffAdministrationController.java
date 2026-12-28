package com.aicafe.staff;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
@RestController @RequestMapping("/api/v1/staff/users")
public class StaffAdministrationController {
 private final StaffAdministrationService service;
 public StaffAdministrationController(StaffAdministrationService service){this.service=service;}
 @GetMapping public List<StaffUserResponse> list(){return service.list().stream().map(StaffUserResponse::from).toList();}
 @PostMapping @ResponseStatus(HttpStatus.CREATED)
 public StaffUserResponse create(@Valid @RequestBody CreateStaffRequest request){
  return StaffUserResponse.from(service.create(request.username(),request.password(),request.role()));
 }
 @PatchMapping("/{id}/active")
 public StaffUserResponse setActive(@PathVariable UUID id,@Valid @RequestBody ActiveRequest request,Authentication auth){
  return StaffUserResponse.from(service.setActive(id,request.active(),auth.getName()));
 }
 @PatchMapping("/{id}/role")
 public StaffUserResponse setRole(@PathVariable UUID id,@Valid @RequestBody RoleRequest request,Authentication auth){
  return StaffUserResponse.from(service.setRole(id,request.role(),auth.getName()));
 }
 public record CreateStaffRequest(@NotBlank @Pattern(regexp="[A-Za-z0-9._-]{3,32}") String username,
  @NotBlank @Size(min=12,max=72) String password,@NotNull StaffRole role){}
 public record ActiveRequest(@NotNull Boolean active){}
 public record RoleRequest(@NotNull StaffRole role){}
 public record StaffUserResponse(UUID id,String username,StaffRole role,boolean active,Instant createdAt){
  static StaffUserResponse from(StaffUser u){return new StaffUserResponse(u.getId(),u.getUsername(),u.getRole(),u.isActive(),u.getCreatedAt());}
 }
}