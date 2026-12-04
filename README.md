# Eclipse SLM - AAS SDK

Java SDK for working with Asset Administration Shell (AAS).

## Modules

- `aas.model` – Shared model classes for working with AAS.
- `aas.repositories` – Reusable components to implement AAS repositories.
- `aas.clients/` – Clients for the AAS HTTP APIs (IDTA-01002 Part 2), one module per service, with the parent POM `aas.clients.parent`:
  - `aas.clients.core` – shared configuration, errors, paging, ValueOnly and authentication;
  - `aas.clients.submodel-service`, `aas.clients.shell-service`;
  - `aas.clients.submodel-repository`, `aas.clients.shell-repository`;
  - `aas.clients.submodel-registry`, `aas.clients.shell-registry`, `aas.clients.discovery`;
  - `aas.clients.aasx-file`, `aas.clients.concept-description-repository`;
  - `aas.clients.bom` – BOM for the client modules and the Feign, HttpClient 5 and AAS4J versions they need.
- `aas.test` – Testcontainers for Eclipse BaSyx, used by the tests.

## Clients

Import the BOM (before `spring-cloud-dependencies`) and add the clients you need:

```xml
<dependencyManagement>
    <dependencies>
        <dependency>
            <groupId>org.eclipse.slm</groupId>
            <artifactId>aas.clients.bom</artifactId>
            <version>1.1.0-SNAPSHOT</version>
            <type>pom</type>
            <scope>import</scope>
        </dependency>
    </dependencies>
</dependencyManagement>

<dependencies>
    <dependency>
        <groupId>org.eclipse.slm</groupId>
        <artifactId>aas.clients.submodel-repository</artifactId>
    </dependency>
</dependencies>
```

```java
var repository = SubmodelRepositoryClient.builder("http://localhost:8081")
        .auth(new BearerTokenAuthRequestInterceptor(token))
        .build();
Submodel submodel = repository.getSubmodel("https://example.com/ids/sm/4711");
```

- [Clients guide](docs/clients/README.md): modules, Spring factories and properties, profiles, API versions, ValueOnly, attachments, asynchronous requests, BaSyx notes.
- [Migration from `aas.clients`](docs/clients/MIGRATION.md): the old `aas.clients` module was removed in 1.1.0.

## Build

```bash
mvn clean verify -Dgpg.skip=true
```

Integration tests (`*IntegrationTest`) start Eclipse BaSyx containers and need Docker.

### Releasing

`aas.clients.bom` has no parent, so its version is hardcoded in `aas.clients/aas.clients.bom/pom.xml`.
Set the version of all modules, including the BOM, for example to 1.2.0:

```bash
mvn versions:set -DnewVersion=1.2.0 -DprocessAllModules=true
```

Then check that `aas.clients/aas.clients.bom/pom.xml` has the new version too.

## License

This project is licensed under the MIT License. See [`LICENSE`](LICENSE) for details.
