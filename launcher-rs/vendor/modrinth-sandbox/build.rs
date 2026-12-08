// Velo: the upstream script builds a Java agent (the "sandbox API": opening links and folders from inside the sandbox)
// with Gradle. Velo does not start that agent, so an empty file stands in for it.
fn main() {
    let out = std::path::PathBuf::from(std::env::var_os("OUT_DIR").unwrap());
    std::fs::write(out.join("SandboxAgent.jar"), []).unwrap();
}
