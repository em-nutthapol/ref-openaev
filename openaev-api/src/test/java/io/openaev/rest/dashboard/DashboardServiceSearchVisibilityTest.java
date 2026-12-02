package io.openaev.rest.dashboard;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import io.openaev.context.TxCtx;
import io.openaev.database.model.Capability;
import io.openaev.database.model.User;
import io.openaev.database.raw.RawUserAuth;
import io.openaev.database.repository.UserRepository;
import io.openaev.engine.facade.EngineService;
import io.openaev.service.UserService;
import io.openaev.utils.mapper.RawUserAuthMapper;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** Rule: the global search uses the same visibility as the scenario and simulation listings. */
@ExtendWith(MockitoExtension.class)
class DashboardServiceSearchVisibilityTest {

  @Mock private EngineService engineService;
  @Mock private UserRepository userRepository;
  @Mock private UserService userService;
  @Mock private RawUserAuthMapper rawUserAuthMapper;
  private DashboardService dashboardService;

  @BeforeEach
  void setUp() {
    dashboardService =
        new DashboardService(
            null, engineService, userRepository, userService, null, null, rawUserAuthMapper, null);
  }

  private User user(boolean adminOrBypass, Set<Capability> capabilities) {
    User user = mock(User.class);
    when(user.isAdminOrBypass()).thenReturn(adminOrBypass);
    if (!adminOrBypass) {
      when(user.getCapabilities()).thenReturn(capabilities);
    }
    return user;
  }

  @Test
  void search_fullVisibilityUser_isNotGrantScoped() {
    User user = user(false, Set.of(Capability.ACCESS_ASSESSMENT));
    when(userService.currentUser()).thenReturn(user);

    dashboardService.search(TxCtx.missing(), "alpha");

    verify(engineService).search(any(), isNull(), eq("alpha"), isNull());
    verifyNoInteractions(userRepository, rawUserAuthMapper);
  }

  @Test
  void search_adminUser_isNotGrantScoped() {
    User user = user(true, Set.of());
    when(userService.currentUser()).thenReturn(user);

    dashboardService.search(TxCtx.missing(), "alpha");

    verify(engineService).search(any(), isNull(), eq("alpha"), isNull());
    verifyNoInteractions(userRepository, rawUserAuthMapper);
  }

  @Test
  void search_userWithoutFullVisibility_isScopedToItsGrants() {
    User user = user(false, Set.of());
    when(user.getId()).thenReturn("u-1");
    when(userService.currentUser()).thenReturn(user);
    RawUserAuth auth = mock(RawUserAuth.class);
    when(userRepository.getUserWithAuth("u-1")).thenReturn(List.of());
    when(rawUserAuthMapper.toRawUserAuth(anyList())).thenReturn(auth);

    dashboardService.search(TxCtx.missing(), "alpha");

    verify(engineService).search(any(), eq(auth), eq("alpha"), isNull());
  }
}
