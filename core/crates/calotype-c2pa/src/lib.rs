// SPDX-License-Identifier: Apache-2.0
//! Content Credentials (C2PA, ADR-0010): the ProcessingRecord as a signed manifest inside the JPEG.
//!
//! The private key never enters this crate: on Android it is a Keystore key, reached through
//! [`KeySigner`]. Its certificate is self-signed here (C2PA accepts that with `CA:FALSE`, the
//! `digitalSignature` key usage and a claim-signing EKU; the Keystore's own certificate has none
//! of those). Verifiers report it as untrusted until the key chains to a C2PA trust list.

use std::io::Cursor;
use std::sync::Arc;

use c2pa::{Builder, CallbackSigner, SigningAlg};
use rcgen::{
    CertificateParams, DnType, ExtendedKeyUsagePurpose, IsCa, KeyIdMethod, KeyUsagePurpose,
    PublicKeyData, SignatureAlgorithm, SigningKey,
};

/// Label of the assertion that carries the ProcessingRecord.
pub const RECORD_LABEL: &str = "com.codeaiforge.calotype.record";

/// IPTC digital source type: one capture, computationally processed (merge, tone), not generated.
const COMPUTATIONAL_CAPTURE: &str =
    "http://cv.iptc.org/newscodes/digitalsourcetype/computationalCapture";

/// c2pa-kp-claimSigning.
const CLAIM_SIGNING: [u64; 9] = [1, 3, 6, 1, 4, 1, 62558, 2, 1];

#[derive(Debug, thiserror::Error)]
pub enum Error {
    #[error("public key: {0}")]
    PublicKey(String),
    #[error("certificate: {0}")]
    Certificate(#[from] rcgen::Error),
    #[error("record: {0}")]
    Record(#[from] serde_json::Error),
    #[error("c2pa: {0}")]
    C2pa(#[from] c2pa::Error),
}

/// An ECDSA P-256 / SHA-256 key held elsewhere (the Android Keystore).
pub trait KeySigner: Send + Sync {
    /// The public key as X.509 SubjectPublicKeyInfo DER (Java's `PublicKey.getEncoded()`).
    fn public_key(&self) -> Vec<u8>;
    /// A DER-encoded signature over `data` (what `Signature("SHA256withECDSA")` returns).
    fn sign(&self, data: &[u8]) -> Result<Vec<u8>, String>;
}

/// [`KeySigner`] as rcgen's signing key.
struct Remote<'a> {
    key: &'a dyn KeySigner,
    point: Vec<u8>,
}

impl<'a> Remote<'a> {
    fn new(key: &'a dyn KeySigner) -> Result<Self, Error> {
        // ponytail: a P-256 SPKI is a fixed 26-byte header and the 65-byte uncompressed point.
        let spki = key.public_key();
        match spki.len().checked_sub(65).map(|i| &spki[i..]) {
            Some(point) if spki.len() == 91 && point[0] == 0x04 => Ok(Self {
                key,
                point: point.to_vec(),
            }),
            _ => Err(Error::PublicKey(format!(
                "not a P-256 key ({} bytes)",
                spki.len()
            ))),
        }
    }
}

impl PublicKeyData for Remote<'_> {
    fn der_bytes(&self) -> &[u8] {
        &self.point
    }

    fn algorithm(&self) -> &'static SignatureAlgorithm {
        &rcgen::PKCS_ECDSA_P256_SHA256
    }
}

impl SigningKey for Remote<'_> {
    fn sign(&self, msg: &[u8]) -> Result<Vec<u8>, rcgen::Error> {
        self.key.sign(msg).map_err(|_| rcgen::Error::RemoteKeyError)
    }
}

/// A self-signed certificate (PEM) for `key`, fit for signing C2PA claims. Make it once per key
/// and keep it: each call costs a signature.
pub fn certificate(key: &dyn KeySigner) -> Result<String, Error> {
    let mut p = CertificateParams::default();
    p.distinguished_name
        .push(DnType::OrganizationName, "Calotype");
    p.distinguished_name
        .push(DnType::CommonName, "Calotype on-device signing key");
    p.is_ca = IsCa::ExplicitNoCa;
    p.key_usages = vec![KeyUsagePurpose::DigitalSignature];
    p.extended_key_usages = vec![
        ExtendedKeyUsagePurpose::EmailProtection,
        ExtendedKeyUsagePurpose::Other(CLAIM_SIGNING.to_vec()),
    ];
    let remote = Remote::new(key)?;
    // One certificate per key: the serial is taken from the key (positive, 16 bytes of x).
    let mut serial = remote.point[1..17].to_vec();
    serial[0] &= 0x7f;
    p.serial_number = Some(serial.into());
    // Without rcgen's crypto the key identifier would be empty, which C2PA rejects.
    p.key_identifier_method = KeyIdMethod::PreSpecified(remote.point[1..21].to_vec());
    p.use_authority_key_identifier_extension = true;
    p.not_before = rcgen::date_time_ymd(2026, 1, 1);
    p.not_after = rcgen::date_time_ymd(2051, 1, 1);
    Ok(p.self_signed(&remote)?.pem())
}

/// `jpeg` with a signed C2PA manifest: created by a computational capture, carrying the
/// ProcessingRecord (`record_json`) as the [`RECORD_LABEL`] assertion.
pub fn sign_jpeg(
    jpeg: &[u8],
    record_json: &str,
    cert_pem: &str,
    key: Arc<dyn KeySigner>,
) -> Result<Vec<u8>, Error> {
    let record: serde_json::Value = serde_json::from_str(record_json)?;
    let manifest = serde_json::json!({
        "claim_generator_info": [{ "name": "Calotype", "version": env!("CARGO_PKG_VERSION") }],
        "assertions": [
            { "label": "c2pa.actions", "data": { "actions": [
                { "action": "c2pa.created", "digitalSourceType": COMPUTATIONAL_CAPTURE }
            ] } },
            { "label": RECORD_LABEL, "data": record }
        ]
    });
    let mut builder = Builder::default().with_definition(manifest.to_string().as_str())?;
    let signer = CallbackSigner::new(
        move |_, data: &[u8]| {
            key.sign(data)
                .map_err(|e| c2pa::Error::OtherError(e.into()))
        },
        SigningAlg::Es256,
        cert_pem.as_bytes().to_vec(),
    );
    let mut out = Cursor::new(Vec::new());
    builder.sign(&signer, "image/jpeg", &mut Cursor::new(jpeg), &mut out)?;
    Ok(out.into_inner())
}

/// Reads `jpeg`'s manifest: the validation state (`Valid` for our self-signed key, `Trusted` only
/// once it chains to a trust list) and the carried ProcessingRecord, if any.
pub fn verify(jpeg: &[u8]) -> Result<(c2pa::ValidationState, Option<serde_json::Value>), Error> {
    let reader = c2pa::Reader::default().with_stream("image/jpeg", Cursor::new(jpeg))?;
    let record = reader
        .active_manifest()
        .and_then(|m| m.find_assertion(RECORD_LABEL).ok());
    Ok((reader.validation_state(), record))
}

#[cfg(test)]
mod tests {
    use super::*;
    use c2pa::{Reader, ValidationState};
    use p256::ecdsa::signature::Signer;
    use p256::pkcs8::EncodePublicKey;

    /// A software key standing in for the Keystore.
    struct TestKey(p256::ecdsa::SigningKey);

    impl KeySigner for TestKey {
        fn public_key(&self) -> Vec<u8> {
            self.0
                .verifying_key()
                .to_public_key_der()
                .unwrap()
                .into_vec()
        }

        fn sign(&self, data: &[u8]) -> Result<Vec<u8>, String> {
            let sig: p256::ecdsa::Signature = self.0.sign(data);
            Ok(sig.to_der().as_bytes().to_vec())
        }
    }

    fn jpeg() -> Vec<u8> {
        let img = image::RgbImage::from_pixel(64, 48, image::Rgb([120, 90, 60]));
        let mut out = Vec::new();
        img.write_to(&mut Cursor::new(&mut out), image::ImageFormat::Jpeg)
            .unwrap();
        out
    }

    #[test]
    fn a_signed_jpeg_verifies_and_carries_the_record() {
        let key = Arc::new(TestKey(
            p256::ecdsa::SigningKey::from_slice(&[7; 32]).unwrap(),
        ));
        let cert = certificate(key.as_ref()).unwrap();
        let record = r#"{"generative":false,"steps":[{"name":"merge"}]}"#;
        let signed = sign_jpeg(&jpeg(), record, &cert, key).unwrap();

        let reader = Reader::default()
            .with_stream("image/jpeg", Cursor::new(&signed))
            .unwrap();
        // Valid: signature and hashes check out; only the trust list is missing.
        assert_eq!(
            reader.validation_state(),
            ValidationState::Valid,
            "{reader}"
        );
        let manifest = reader.active_manifest().unwrap();
        let carried: serde_json::Value = manifest.find_assertion(RECORD_LABEL).unwrap();
        assert_eq!(carried["generative"], false);
        assert_eq!(carried["steps"][0]["name"], "merge");
    }

    /// An Ultra HDR JPEG (#110) is signed whole, gain map included, and keeps its gain map: the
    /// manifest goes in before the MPF segment, whose offsets count from itself.
    #[test]
    fn an_ultra_hdr_jpeg_verifies_and_keeps_its_gain_map() {
        use calotype_finish::{hdr::GainMap, ultra_hdr};
        let map = GainMap {
            image: calotype_image::Plane::from_vec(
                16,
                12,
                (0..192).map(|i| [i as u16 * 300; 3]).collect(),
            ),
            max_log2: 2.0,
        };
        let gain_map = ultra_hdr::encode_gain_map(&map).unwrap();
        let file = ultra_hdr::assemble(&jpeg(), &gain_map, map.max_log2).unwrap();
        let key = Arc::new(TestKey(
            p256::ecdsa::SigningKey::from_slice(&[7; 32]).unwrap(),
        ));
        let cert = certificate(key.as_ref()).unwrap();
        let signed = sign_jpeg(&file, r#"{"generative":false}"#, &cert, key).unwrap();
        let (state, record) = verify(&signed).unwrap();
        assert_eq!(state, ValidationState::Valid);
        assert_eq!(record.unwrap()["generative"], false);
        assert_eq!(
            ultra_hdr::gain_map_of(&signed),
            ultra_hdr::gain_map_of(&file)
        );
        assert!(ultra_hdr::gain_map_of(&signed).is_some());
    }

    /// The camera's encoder (#112) gives a bare bitstream: no APP0 or APP1 at all before the
    /// orientation tag and the gain map go in. Such a file signs and verifies the same way.
    #[test]
    fn an_ultra_hdr_jpeg_without_app_segments_verifies() {
        use calotype_finish::{hdr::GainMap, ultra_hdr};
        let mut bare = jpeg();
        assert_eq!(bare[2..4], [0xFF, 0xE0], "the test JPEG starts with JFIF");
        let app0 = 2 + usize::from(u16::from_be_bytes([bare[4], bare[5]]));
        bare.drain(2..2 + app0);
        assert!(image::load_from_memory(&bare).is_ok());
        let map = GainMap {
            image: calotype_image::Plane::from_vec(16, 12, vec![[9000; 3]; 192]),
            max_log2: 1.0,
        };
        let gain_map = ultra_hdr::encode_gain_map(&map).unwrap();
        let file = ultra_hdr::assemble(&bare, &gain_map, map.max_log2).unwrap();
        let key = Arc::new(TestKey(
            p256::ecdsa::SigningKey::from_slice(&[7; 32]).unwrap(),
        ));
        let cert = certificate(key.as_ref()).unwrap();
        let signed = sign_jpeg(&file, r#"{"generative":false}"#, &cert, key).unwrap();
        let reader = Reader::default()
            .with_stream("image/jpeg", Cursor::new(&signed))
            .unwrap();
        assert_eq!(
            reader.validation_state(),
            ValidationState::Valid,
            "{reader}"
        );
        assert!(ultra_hdr::gain_map_of(&signed).is_some());
    }

    #[test]
    fn a_key_that_is_not_p256_is_refused() {
        struct Rsa;
        impl KeySigner for Rsa {
            fn public_key(&self) -> Vec<u8> {
                vec![0x30; 294]
            }
            fn sign(&self, _: &[u8]) -> Result<Vec<u8>, String> {
                Err("unused".into())
            }
        }
        assert!(matches!(certificate(&Rsa), Err(Error::PublicKey(_))));
    }
}
