// SPDX-License-Identifier: Apache-2.0
//! Ultra HDR JPEG (Android 14+, Adobe gain map 1.0), written around an existing JPEG (#110,
//! ADR-0034).
//!
//! The SDR JPEG's bytes stay as they are; two segments go in after its leading APP0/APP1
//! segments (JFIF, EXIF): an XMP packet naming the gain map (Google container directory,
//! `hdrgm:Version`), and a Multi-Picture Format (CIPA DC-007) directory pointing at the gain map,
//! a small grey JPEG appended after the photo's end with its own XMP (`hdrgm` parameters).
//! Viewers that know nothing of gain maps read the first JPEG and stop at its end.
//!
//! The MPF offsets count from the MPF segment's own header, so segments added before it later
//! (EXIF GPS, the C2PA manifest) do not break them; nothing may be added between it and the end
//! of the file.

use crate::hdr::{GainMap, OFFSET};

/// Quality of the gain map's JPEG: smooth, mostly flat, so small at any quality.
pub const GAIN_MAP_QUALITY: u8 = 85;

const XMP_ID: &[u8] = b"http://ns.adobe.com/xap/1.0/\0";
const MPF_ID: &[u8] = b"MPF\0";

/// The gain map as a grey JPEG (no metadata yet).
pub fn encode_gain_map(map: &GainMap) -> Result<Vec<u8>, image::ImageError> {
    let grey: Vec<u8> = map.image.data.iter().map(|p| (p[0] >> 8) as u8).collect();
    let mut out = Vec::new();
    image::codecs::jpeg::JpegEncoder::new_with_quality(&mut out, GAIN_MAP_QUALITY).encode(
        &grey,
        map.image.width as u32,
        map.image.height as u32,
        image::ExtendedColorType::L8,
    )?;
    Ok(out)
}

/// `primary` (the SDR JPEG) and `gain_map` (from [`encode_gain_map`]) as one Ultra HDR JPEG whose
/// gain map brightens by up to 2^`max_log2`. `None` if either is not a JPEG.
pub fn assemble(primary: &[u8], gain_map: &[u8], max_log2: f32) -> Option<Vec<u8>> {
    if !is_jpeg(primary) || !is_jpeg(gain_map) {
        return None;
    }
    let secondary = insert(
        gain_map,
        after_app(gain_map, &[0xE0]),
        &app(0xE1, XMP_ID, secondary_xmp(max_log2).as_bytes())?,
    );
    let xmp = app(0xE1, XMP_ID, primary_xmp(secondary.len()).as_bytes())?;
    let at = after_app(primary, &[0xE0, 0xE1]);
    // The MPF segment's size does not depend on its values.
    let mpf_len = app(0xE2, MPF_ID, &mpf(0, 0, 0))?.len();
    let primary_len = primary.len() + xmp.len() + mpf_len;
    // Offsets count from the TIFF header, just after "FF E2 len MPF\0".
    let header = at + xmp.len() + 4 + MPF_ID.len();
    let mpf = app(
        0xE2,
        MPF_ID,
        &mpf(primary_len, secondary.len(), primary_len - header),
    )?;
    let mut out = Vec::with_capacity(primary_len + secondary.len());
    out.extend_from_slice(&primary[..at]);
    out.extend_from_slice(&xmp);
    out.extend_from_slice(&mpf);
    out.extend_from_slice(&primary[at..]);
    out.extend_from_slice(&secondary);
    Some(out)
}

/// The gain map JPEG of an Ultra HDR `file`, found through its MPF directory; `None` when there is
/// none (a plain JPEG) or the directory does not point at a JPEG.
pub fn gain_map_of(file: &[u8]) -> Option<&[u8]> {
    let (at, seg) = segments(file).find(|&(_, s)| s[1] == 0xE2 && s[4..].starts_with(MPF_ID))?;
    let header = at + 4 + MPF_ID.len();
    let tiff = &seg[4 + MPF_ID.len()..];
    if !tiff.starts_with(b"MM\0\x2A") {
        return None;
    }
    let u16_at = |i: usize| Some(u16::from_be_bytes(tiff.get(i..i + 2)?.try_into().ok()?));
    let u32_at = |i: usize| Some(u32::from_be_bytes(tiff.get(i..i + 4)?.try_into().ok()?) as usize);
    let ifd = u32_at(4)?;
    let entries = (0..u16_at(ifd)? as usize).map(|k| ifd + 2 + 12 * k);
    let mp = entries
        .into_iter()
        .find(|&e| u16_at(e) == Some(0xB002))
        .and_then(|e| u32_at(e + 8))?;
    // The second MP entry: attribute, size, offset.
    let (size, offset) = (u32_at(mp + 16 + 4)?, u32_at(mp + 16 + 8)?);
    let image = file.get(header + offset..header + offset + size)?;
    is_jpeg(image).then_some(image)
}

fn is_jpeg(b: &[u8]) -> bool {
    b.len() > 4 && b[..2] == [0xFF, 0xD8]
}

/// The header segments before the image data: (position, bytes from the marker to the end).
fn segments(jpeg: &[u8]) -> impl Iterator<Item = (usize, &[u8])> {
    let mut at = 2;
    std::iter::from_fn(move || {
        let head = jpeg.get(at..at + 4)?;
        // Start of scan: the header ends.
        if head[0] != 0xFF || head[1] == 0xDA {
            return None;
        }
        let len = 2 + usize::from(u16::from_be_bytes([head[2], head[3]]));
        let seg = jpeg.get(at..at + len)?;
        let found = (at, seg);
        at += len;
        Some(found)
    })
}

/// Where the run of leading segments with one of `markers` (after SOI) ends.
fn after_app(jpeg: &[u8], markers: &[u8]) -> usize {
    segments(jpeg)
        .take_while(|(_, s)| markers.contains(&s[1]))
        .last()
        .map_or(2, |(at, s)| at + s.len())
}

fn insert(jpeg: &[u8], at: usize, segment: &[u8]) -> Vec<u8> {
    let mut out = Vec::with_capacity(jpeg.len() + segment.len());
    out.extend_from_slice(&jpeg[..at]);
    out.extend_from_slice(segment);
    out.extend_from_slice(&jpeg[at..]);
    out
}

/// An APPn segment: marker, length, `id`, `payload`. `None` if it does not fit in one segment.
fn app(marker: u8, id: &[u8], payload: &[u8]) -> Option<Vec<u8>> {
    let len = u16::try_from(2 + id.len() + payload.len()).ok()?;
    let mut s = vec![0xFF, marker];
    s.extend_from_slice(&len.to_be_bytes());
    s.extend_from_slice(id);
    s.extend_from_slice(payload);
    Some(s)
}

/// The MPF directory (big-endian TIFF): version "0100", two images, and their entries — the
/// primary (baseline MP primary image) at offset 0, the gain map at `offset` from this header.
fn mpf(primary_len: usize, secondary_len: usize, offset: usize) -> Vec<u8> {
    const ENTRIES_AT: u32 = 8 + 2 + 3 * 12 + 4;
    let mut t = Vec::with_capacity(ENTRIES_AT as usize + 32);
    t.extend_from_slice(b"MM\0\x2A");
    t.extend_from_slice(&8u32.to_be_bytes());
    t.extend_from_slice(&3u16.to_be_bytes());
    // MPFVersion, UNDEFINED × 4.
    t.extend_from_slice(&[0xB0, 0x00, 0x00, 0x07, 0, 0, 0, 4]);
    t.extend_from_slice(b"0100");
    // NumberOfImages, LONG × 1.
    t.extend_from_slice(&[0xB0, 0x01, 0x00, 0x04, 0, 0, 0, 1]);
    t.extend_from_slice(&2u32.to_be_bytes());
    // MPEntry, UNDEFINED × 32, at ENTRIES_AT.
    t.extend_from_slice(&[0xB0, 0x02, 0x00, 0x07, 0, 0, 0, 32]);
    t.extend_from_slice(&ENTRIES_AT.to_be_bytes());
    // No next IFD.
    t.extend_from_slice(&0u32.to_be_bytes());
    for (attribute, size, offset) in [(0x0003_0000u32, primary_len, 0), (0, secondary_len, offset)]
    {
        t.extend_from_slice(&attribute.to_be_bytes());
        t.extend_from_slice(&(size as u32).to_be_bytes());
        t.extend_from_slice(&(offset as u32).to_be_bytes());
        t.extend_from_slice(&[0; 4]);
    }
    t
}

fn primary_xmp(gain_map_len: usize) -> String {
    format!(
        r#"<x:xmpmeta xmlns:x="adobe:ns:meta/" x:xmptk="Calotype">
 <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
  <rdf:Description rdf:about=""
    xmlns:Container="http://ns.google.com/photos/1.0/container/"
    xmlns:Item="http://ns.google.com/photos/1.0/container/item/"
    xmlns:hdrgm="http://ns.adobe.com/hdr-gain-map/1.0/"
   hdrgm:Version="1.0">
   <Container:Directory>
    <rdf:Seq>
     <rdf:li rdf:parseType="Resource">
      <Container:Item Item:Semantic="Primary" Item:Mime="image/jpeg"/>
     </rdf:li>
     <rdf:li rdf:parseType="Resource">
      <Container:Item Item:Semantic="GainMap" Item:Mime="image/jpeg" Item:Length="{gain_map_len}"/>
     </rdf:li>
    </rdf:Seq>
   </Container:Directory>
  </rdf:Description>
 </rdf:RDF>
</x:xmpmeta>"#
    )
}

/// Gain from 1× (`GainMapMin` 0) to 2^`max_log2`, linear in log2 (`Gamma` 1), at full strength on
/// screens with that much headroom (`HDRCapacityMax`) and none on SDR screens.
fn secondary_xmp(max_log2: f32) -> String {
    format!(
        r#"<x:xmpmeta xmlns:x="adobe:ns:meta/" x:xmptk="Calotype">
 <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
  <rdf:Description rdf:about=""
    xmlns:hdrgm="http://ns.adobe.com/hdr-gain-map/1.0/"
   hdrgm:Version="1.0"
   hdrgm:GainMapMin="0"
   hdrgm:GainMapMax="{max_log2:.6}"
   hdrgm:Gamma="1"
   hdrgm:OffsetSDR="{OFFSET:.6}"
   hdrgm:OffsetHDR="{OFFSET:.6}"
   hdrgm:HDRCapacityMin="0"
   hdrgm:HDRCapacityMax="{max_log2:.6}"
   hdrgm:BaseRenditionIsHDR="False"/>
 </rdf:RDF>
</x:xmpmeta>"#
    )
}

#[cfg(test)]
mod tests {
    use super::*;
    use calotype_image::Plane;

    fn jpeg(w: u32, h: u32, v: u8) -> Vec<u8> {
        let mut out = Vec::new();
        image::codecs::jpeg::JpegEncoder::new_with_quality(&mut out, 90)
            .encode(
                &vec![v; (w * h * 3) as usize],
                w,
                h,
                image::ExtendedColorType::Rgb8,
            )
            .unwrap();
        out
    }

    fn map() -> GainMap {
        GainMap {
            image: Plane::from_vec(8, 6, (0..48).map(|i| [i as u16 * 1000; 3]).collect()),
            max_log2: 2.5,
        }
    }

    #[test]
    fn the_photo_stays_byte_for_byte_and_the_gain_map_is_found_through_mpf() {
        let sdr = jpeg(32, 24, 200);
        let gm = encode_gain_map(&map()).unwrap();
        let file = assemble(&sdr, &gm, 2.5).unwrap();
        // The SDR JPEG's own bytes, in order, with two segments added after its JFIF segment.
        let at = after_app(&sdr, &[0xE0]);
        assert_eq!(file[..at], sdr[..at]);
        let found = gain_map_of(&file).expect("MPF points at the gain map");
        let end = file.len() - found.len();
        assert_eq!(file[end - (sdr.len() - at)..end], sdr[at..]);

        assert!(
            found.ends_with(&gm[gm.len() - 100..]),
            "the gain map's pixels"
        );
        let text = String::from_utf8_lossy(found);
        assert!(text.contains(r#"hdrgm:GainMapMax="2.500000""#));
        assert!(String::from_utf8_lossy(&file).contains(&format!(
            r#"Item:Semantic="GainMap" Item:Mime="image/jpeg" Item:Length="{}""#,
            found.len()
        )));
        // Plain viewers decode the SDR photo; the gain map decodes on its own as grey.
        let shown = image::load_from_memory(&file).unwrap();
        assert_eq!((shown.width(), shown.height()), (32, 24));
        let grey = image::load_from_memory(found).unwrap();
        assert_eq!(
            (grey.width(), grey.height(), grey.color()),
            (8, 6, image::ColorType::L8)
        );
        assert_eq!(gain_map_of(&sdr), None, "a plain JPEG has none");
    }

    #[test]
    fn segments_added_before_mpf_keep_the_gain_map_reachable() {
        let file = assemble(&jpeg(16, 16, 90), &encode_gain_map(&map()).unwrap(), 1.0).unwrap();
        let found = gain_map_of(&file).unwrap().to_vec();
        // An EXIF GPS edit or a C2PA manifest goes in near the start, before the MPF segment.
        let mut edited = file[..2].to_vec();
        edited.extend_from_slice(&app(0xEB, b"JP", &[0u8; 5000]).unwrap());
        edited.extend_from_slice(&file[2..]);
        assert_eq!(gain_map_of(&edited), Some(&found[..]));
    }
}
