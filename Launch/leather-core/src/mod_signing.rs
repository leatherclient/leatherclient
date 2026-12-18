// whoopsie we were just downloading companion from the server with no sig check or anything,
// welp hope this is good enough:
// Dual independent Ed25519 minisign keys (Alpha + Omega), BLAKE2b-512 prehash, SHA-1 + SHA-256 +
// SHA-512 triple digest check, exact byte-length pinning, ZIP magic bytes, and path-bound signed
// trusted comments so you can't even swap two legitimately signed jars between MC versions.

use base64::Engine;
use sha1::Digest as _;
use sha2::{Sha256, Sha512};

pub const MOD_PUBKEY_ALPHA: &str = "dW50cnVzdGVkIGNvbW1lbnQ6IG1pbmlzaWduIHB1YmxpYyBrZXk6IDRBRTJBRUQ5MDZCNjI4NjcKUldSSzRxN1pCcllvWjBJczlKRFBzWGV3aTIxMi8ycXBYcGlTQ2dLT2M5azBJcWVOTWh4cTNMRVoK";
pub const MOD_PUBKEY_OMEGA: &str = "dW50cnVzdGVkIGNvbW1lbnQ6IG1pbmlzaWduIHB1YmxpYyBrZXk6IEYyOUZDMkM5NTc0RDY1NjAKUldUeW44TEpWMDFsWUFOdmxRbDByS2JJZXc3ZmNqRStmaVdmRVhFTjN6QS9PZGx0QW80SlZwQ0sK";

const MAX_MANIFEST_BYTES: usize = 2 * 1024 * 1024;
const MAX_MOD_JAR_BYTES: usize = 64 * 1024 * 1024;
const ZIP_MAGIC: [u8; 4] = [0x50, 0x4B, 0x03, 0x04];

#[derive(Debug, Clone)]
pub struct SignedJarSpec {
    pub sha1: String,
    pub sha256: String,
    pub sha512: String,
    pub size: u64,
    pub sig_alpha: String,
    pub sig_omega: String,
}

fn decode_b64_utf8(b64: &str, label: &str) -> Result<String, String> {
    let raw = base64::engine::general_purpose::STANDARD
        .decode(b64.trim())
        .map_err(|e| format!("Invalid base64 in {}: {}", label, e))?;
    String::from_utf8(raw).map_err(|e| format!("Non-UTF8 in {}: {}", label, e))
}

fn hex_lower(bytes: &[u8]) -> String {
    let mut out = String::with_capacity(bytes.len() * 2);
    for b in bytes {
        use std::fmt::Write;
        let _ = write!(&mut out, "{:02x}", b);
    }
    out
}

fn verify_one_key(
    pubkey_b64: &str,
    sig_b64: &str,
    data: &[u8],
    expected_trusted_comment: &str,
    label: &str,
) -> Result<(), String> {
    let pk_text = decode_b64_utf8(pubkey_b64, label)?;
    let pk = minisign_verify::PublicKey::decode(pk_text.trim())
        .map_err(|e| format!("Bad {} public key: {}", label, e))?;

    let sig_text = decode_b64_utf8(sig_b64, label)?;
    let sig = minisign_verify::Signature::decode(sig_text.trim())
        .map_err(|e| format!("Bad {} signature format: {}", label, e))?;

    pk.verify(data, &sig, false)
        .map_err(|e| format!("{} cryptographic signature check FAILED: {}", label, e))?;

    if sig.trusted_comment() != expected_trusted_comment {
        return Err(format!(
            "{} trusted comment mismatch (possible cross-version substitution or tampering)",
            label
        ));
    }
    Ok(())
}

/// Verifies `versions.json` raw bytes against BOTH Alpha and Omega Ed25519 minisign keys
/// plus SHA-256, SHA-512, and exact byte length bound in the signed trusted comments.
pub fn verify_manifest(
    manifest_bytes: &[u8],
    sig_alpha_b64: &str,
    sig_omega_b64: &str,
) -> Result<(), String> {
    if manifest_bytes.is_empty() || manifest_bytes.len() > MAX_MANIFEST_BYTES {
        return Err(format!("Manifest size out of bounds ({} bytes)", manifest_bytes.len()));
    }
    let sha256_hex = hex_lower(&Sha256::digest(manifest_bytes));
    let sha512_hex = hex_lower(&Sha512::digest(manifest_bytes));
    let expected_tc = format!(
        "leather-manifest-v1|sha256={}|sha512={}|bytes={}",
        sha256_hex,
        sha512_hex,
        manifest_bytes.len()
    );

    verify_one_key(MOD_PUBKEY_ALPHA, sig_alpha_b64, manifest_bytes, &expected_tc, "manifest-alpha")?;
    verify_one_key(MOD_PUBKEY_OMEGA, sig_omega_b64, manifest_bytes, &expected_tc, "manifest-omega")?;
    Ok(())
}

/// Verifies a downloaded companion or bridge JAR against all 7 gates:
/// ZIP magic, exact byte size, SHA-1, SHA-256, SHA-512, Alpha Ed25519 minisign + path-bound
/// trusted comment, and Omega Ed25519 minisign + path-bound trusted comment.
pub fn verify_mod_jar(
    asset_path: &str,
    jar_bytes: &[u8],
    spec: &SignedJarSpec,
) -> Result<(), String> {
    if jar_bytes.len() < ZIP_MAGIC.len() || jar_bytes.len() > MAX_MOD_JAR_BYTES {
        return Err(format!("Mod JAR size out of bounds ({} bytes)", jar_bytes.len()));
    }
    if jar_bytes[..4] != ZIP_MAGIC {
        return Err("Downloaded file is not a valid ZIP/JAR (bad magic bytes)".to_string());
    }
    if jar_bytes.len() as u64 != spec.size {
        return Err(format!(
            "Mod JAR byte-length mismatch (expected {}, got {})",
            spec.size,
            jar_bytes.len()
        ));
    }

    let got_sha1 = hex_lower(&sha1::Sha1::digest(jar_bytes));
    if !got_sha1.eq_ignore_ascii_case(&spec.sha1) {
        return Err("Mod JAR SHA-1 mismatch".to_string());
    }
    let got_sha256 = hex_lower(&Sha256::digest(jar_bytes));
    if !got_sha256.eq_ignore_ascii_case(&spec.sha256) {
        return Err("Mod JAR SHA-256 mismatch".to_string());
    }
    let got_sha512 = hex_lower(&Sha512::digest(jar_bytes));
    if !got_sha512.eq_ignore_ascii_case(&spec.sha512) {
        return Err("Mod JAR SHA-512 mismatch".to_string());
    }

    let expected_tc = format!(
        "leather-mod-v1|path={}|sha256={}|sha512={}|bytes={}",
        asset_path,
        got_sha256,
        got_sha512,
        jar_bytes.len()
    );

    verify_one_key(MOD_PUBKEY_ALPHA, &spec.sig_alpha, jar_bytes, &expected_tc, "jar-alpha")?;
    verify_one_key(MOD_PUBKEY_OMEGA, &spec.sig_omega, jar_bytes, &expected_tc, "jar-omega")?;
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::path::PathBuf;

    fn repo_root() -> PathBuf {
        PathBuf::from(env!("CARGO_MANIFEST_DIR"))
            .parent()
            .unwrap()
            .parent()
            .unwrap()
            .to_path_buf()
    }

    #[test]
    fn real_manifest_and_jars_pass_dual_signature_verification() {
        let root = repo_root();
        let mods_dir = root.join("assets/mods");
        let manifest_bytes = std::fs::read(mods_dir.join("versions.json")).unwrap();
        let alpha_sig = std::fs::read_to_string(mods_dir.join("versions.json.alpha.sig")).unwrap();
        let omega_sig = std::fs::read_to_string(mods_dir.join("versions.json.omega.sig")).unwrap();

        verify_manifest(&manifest_bytes, &alpha_sig, &omega_sig).expect("manifest should verify");

        // 1-bit flip on manifest must fail
        let mut bad_manifest = manifest_bytes.clone();
        bad_manifest[10] ^= 0x01;
        assert!(verify_manifest(&bad_manifest, &alpha_sig, &omega_sig).is_err());

        // Verify a real signed companion jar from the manifest
        let json: serde_json::Value = serde_json::from_slice(&manifest_bytes).unwrap();
        let entry = &json["minecraft"]["1.21.1"];
        let path = entry["companion"].as_str().unwrap();
        let spec = SignedJarSpec {
            sha1: entry["companion_sha1"].as_str().unwrap().to_string(),
            sha256: entry["companion_sha256"].as_str().unwrap().to_string(),
            sha512: entry["companion_sha512"].as_str().unwrap().to_string(),
            size: entry["companion_size"].as_u64().unwrap(),
            sig_alpha: entry["companion_sig_alpha"].as_str().unwrap().to_string(),
            sig_omega: entry["companion_sig_omega"].as_str().unwrap().to_string(),
        };
        let jar = std::fs::read(root.join(path)).unwrap();
        verify_mod_jar(path, &jar, &spec).expect("1.21.1 companion jar should verify");

        // Cross-version path substitution must fail
        assert!(verify_mod_jar("assets/mods/1.8.9/LeatherCompanion.jar", &jar, &spec).is_err());

        // 1-bit flip on jar must fail
        let mut tampered = jar.clone();
        tampered[128] ^= 0x01;
        assert!(verify_mod_jar(path, &tampered, &spec).is_err());
    }
}
