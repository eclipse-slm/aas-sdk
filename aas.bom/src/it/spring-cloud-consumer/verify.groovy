// Asserts the versions that a consumer importing aas.bom before the Spring BOMs gets.
def pom = new groovy.xml.XmlSlurper().parse(new File(basedir, 'effective-pom.xml'))
def versions = [:]
pom.dependencies.dependency.each { versions[it.artifactId.text()] = it.version.text() }
println "Managed versions: ${versions}"

def expect = { artifact, expected ->
    assert versions[artifact] == expected : "${artifact}: expected ${expected}, got ${versions[artifact]}"
}
// All SDK artifacts the BOM manages: aas.core, the ten aas.clients.* modules, aas.model and the three aas.server.*
// modules (aas.repositories was removed in 1.1.0 and must not be managed any more)
def sdkArtifacts = ['aas.core', 'aas.model', 'aas.server.core', 'aas.server.spring', 'aas.server.remote'] + [
        'core', 'submodel-registry', 'shell-registry', 'discovery', 'submodel-service', 'shell-service',
        'submodel-repository', 'shell-repository', 'aasx-file', 'concept-description-repository'].collect { 'aas.clients.' + it }
assert sdkArtifacts.size() == 15
sdkArtifacts.each { expect(it, bomVersion) }
def managed = pom.dependencyManagement.dependencies.dependency.collect { it.artifactId.text() }
assert managed.contains('aas.server.core') : 'the effective POM lists no managed SDK artifacts'
assert !managed.contains('aas.repositories') : 'aas.repositories is still managed'
['feign-core', 'feign-jackson3', 'feign-slf4j', 'feign-hc5', 'feign-form'].each { expect(it, feignVersion) }
['aas4j-dataformat-json', 'aas4j-dataformat-xml', 'aas4j-dataformat-aasx'].each { expect(it, aas4jVersion) }
expect('httpclient5', httpclient5Version)
return true
