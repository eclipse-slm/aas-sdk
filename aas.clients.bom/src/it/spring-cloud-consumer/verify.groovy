// Asserts the versions that a consumer importing aas.clients.bom before the Spring BOMs gets.
def pom = new groovy.xml.XmlSlurper().parse(new File(basedir, 'effective-pom.xml'))
def versions = [:]
pom.dependencies.dependency.each { versions[it.artifactId.text()] = it.version.text() }
println "Managed versions: ${versions}"

def expect = { artifact, expected ->
    assert versions[artifact] == expected : "${artifact}: expected ${expected}, got ${versions[artifact]}"
}
expect('aas.clients.submodel-repository', bomVersion)
expect('aas.clients.concept-description-repository', bomVersion)
['feign-core', 'feign-jackson', 'feign-slf4j', 'feign-hc5', 'feign-form'].each { expect(it, feignVersion) }
expect('aas4j-dataformat-json', aas4jVersion)

def (major, minor) = versions['httpclient5'].tokenize('.').take(2)*.toInteger()
assert major == 5 && minor >= 4 : "httpclient5 must be 5.4 or later, got ${versions['httpclient5']}"
return true
