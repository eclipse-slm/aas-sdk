// Asserts the versions that a consumer importing aas.bom before the Spring BOMs gets.
def pom = new groovy.xml.XmlSlurper().parse(new File(basedir, 'effective-pom.xml'))
def versions = [:]
pom.dependencies.dependency.each { versions[it.artifactId.text()] = it.version.text() }
println "Managed versions: ${versions}"

def expect = { artifact, expected ->
    assert versions[artifact] == expected : "${artifact}: expected ${expected}, got ${versions[artifact]}"
}
// All SDK artifacts the BOM manages: aas.core, the ten aas.clients.* modules, aas.model, aas.repositories and the
// three aas.server.* modules
def sdkArtifacts = ['aas.core', 'aas.model', 'aas.repositories', 'aas.server.core', 'aas.server.spring',
        'aas.server.remote'] + [
        'core', 'submodel-registry', 'shell-registry', 'discovery', 'submodel-service', 'shell-service',
        'submodel-repository', 'shell-repository', 'aasx-file', 'concept-description-repository'].collect { 'aas.clients.' + it }
assert sdkArtifacts.size() == 16
sdkArtifacts.each { expect(it, bomVersion) }
['feign-core', 'feign-jackson', 'feign-slf4j', 'feign-hc5', 'feign-form'].each { expect(it, feignVersion) }
expect('aas4j-dataformat-json', aas4jVersion)
expect('httpclient5', httpclient5Version)
return true
