package io.openaev.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.openaev.config.EngineConfig;
import io.openaev.context.TxCtx;
import io.openaev.database.raw.RawGrant;
import io.openaev.database.raw.RawUserAuth;
import io.openaev.engine.model.EsSearch;
import io.openaev.service.CommonSearchService;
import java.io.IOException;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

/** Rule: the global search keeps grant-scoped entities within the grants of a non-admin user. */
class EngineSearchGrantScopeTest {

  private static RawUserAuth user(boolean admin) {
    return new RawUserAuth() {
      @Override
      public String getUser_id() {
        return "u-1";
      }

      @Override
      public boolean getUser_admin() {
        return admin;
      }

      @Override
      public Set<RawGrant> getUser_grants() {
        RawGrant grant = mock(RawGrant.class);
        when(grant.getGrant_resource()).thenReturn("granted-scenario");
        return Set.of(grant);
      }
    };
  }

  private static EngineConfig config() {
    EngineConfig cfg = mock(EngineConfig.class);
    when(cfg.getIndexPattern()).thenReturn("openaev_*");
    return cfg;
  }

  @Test
  @SuppressWarnings("unchecked")
  void es9_search_grantScopedEntities_followUserGrants() throws Exception {
    var client = mock(es9.co.elastic.clients.elasticsearch.ElasticsearchClient.class);
    var driver = mock(io.openaev.engine.impl.elasticsearch.es9.ElasticDriver.class);
    when(driver.elasticClient()).thenReturn(client);
    AtomicReference<String> sent = new AtomicReference<>();
    when(client.search(any(Function.class), eq(EsSearch.class)))
        .thenAnswer(
            inv -> {
              Function<
                      es9.co.elastic.clients.elasticsearch.core.SearchRequest.Builder,
                      es9.co.elastic.clients.util.ObjectBuilder<
                          es9.co.elastic.clients.elasticsearch.core.SearchRequest>>
                  fn = inv.getArgument(0);
              sent.set(
                  fn.apply(new es9.co.elastic.clients.elasticsearch.core.SearchRequest.Builder())
                      .build()
                      .toString());
              throw new IOException("stop");
            });
    var service =
        new io.openaev.engine.impl.elasticsearch.es9.ElasticService(
            mock(EngineContext.class), driver, null, config(), mock(CommonSearchService.class));

    service.search(TxCtx.missing(), user(false), "alpha", null);
    assertThat(sent.get())
        .contains("base_restrictions", "granted-scenario", "base_entity.keyword", "must_not")
        .contains(io.openaev.engine.model.EsBase.GRANT_SCOPED_ENTITIES)
        .contains("\"minimum_should_match\":\"1\"", "\"filter\"");

    service.search(TxCtx.missing(), user(true), "alpha", null);
    assertThat(sent.get()).doesNotContain("base_restrictions");

    service.search(TxCtx.missing(), null, "alpha", null);
    assertThat(sent.get()).doesNotContain("base_restrictions");
  }

  @Test
  @SuppressWarnings("unchecked")
  void es8_search_grantScopedEntities_followUserGrants() throws Exception {
    var client = mock(es8.co.elastic.clients.elasticsearch.ElasticsearchClient.class);
    var driver = mock(io.openaev.engine.impl.elasticsearch.es8.ElasticDriver.class);
    when(driver.elasticClient()).thenReturn(client);
    AtomicReference<String> sent = new AtomicReference<>();
    when(client.search(any(Function.class), eq(EsSearch.class)))
        .thenAnswer(
            inv -> {
              Function<
                      es8.co.elastic.clients.elasticsearch.core.SearchRequest.Builder,
                      es8.co.elastic.clients.util.ObjectBuilder<
                          es8.co.elastic.clients.elasticsearch.core.SearchRequest>>
                  fn = inv.getArgument(0);
              sent.set(
                  fn.apply(new es8.co.elastic.clients.elasticsearch.core.SearchRequest.Builder())
                      .build()
                      .toString());
              throw new IOException("stop");
            });
    var service =
        new io.openaev.engine.impl.elasticsearch.es8.ElasticService(
            mock(EngineContext.class), driver, null, config(), mock(CommonSearchService.class));

    service.search(TxCtx.missing(), user(false), "alpha", null);
    assertThat(sent.get())
        .contains("base_restrictions", "granted-scenario", "base_entity.keyword", "must_not")
        .contains(io.openaev.engine.model.EsBase.GRANT_SCOPED_ENTITIES)
        .contains("\"minimum_should_match\":\"1\"", "\"filter\"");

    service.search(TxCtx.missing(), user(true), "alpha", null);
    assertThat(sent.get()).doesNotContain("base_restrictions");
  }

  @Test
  @SuppressWarnings("unchecked")
  void os3_search_grantScopedEntities_followUserGrants() throws Exception {
    var client = mock(os3.org.opensearch.client.opensearch.OpenSearchClient.class);
    var driver = mock(io.openaev.engine.impl.opensearch.os3.OpenSearchDriver.class);
    when(driver.opensearchClient()).thenReturn(client);
    AtomicReference<String> sent = new AtomicReference<>();
    when(client.search(any(Function.class), eq(EsSearch.class)))
        .thenAnswer(
            inv -> {
              Function<
                      os3.org.opensearch.client.opensearch.core.SearchRequest.Builder,
                      os3.org.opensearch.client.util.ObjectBuilder<
                          os3.org.opensearch.client.opensearch.core.SearchRequest>>
                  fn = inv.getArgument(0);
              sent.set(
                  fn.apply(new os3.org.opensearch.client.opensearch.core.SearchRequest.Builder())
                      .build()
                      .query()
                      .toJsonString());
              throw new IOException("stop");
            });
    var service =
        new io.openaev.engine.impl.opensearch.os3.OpenSearchService(
            mock(EngineContext.class), driver, null, config(), mock(CommonSearchService.class));

    service.search(TxCtx.missing(), user(false), "alpha", null);
    assertThat(sent.get())
        .contains("base_restrictions", "granted-scenario", "base_entity.keyword", "must_not")
        .contains(io.openaev.engine.model.EsBase.GRANT_SCOPED_ENTITIES)
        .contains("\"minimum_should_match\":\"1\"", "\"filter\"");

    service.search(TxCtx.missing(), user(true), "alpha", null);
    assertThat(sent.get()).doesNotContain("base_restrictions");
  }
}
