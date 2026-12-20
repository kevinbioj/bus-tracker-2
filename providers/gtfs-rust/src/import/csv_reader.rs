use std::borrow::Cow;
use std::collections::HashMap;
use std::fs::File;
use std::io::Read;

use anyhow::{Context, Result, bail};
use zip::ZipArchive;

pub struct Row<'a> {
    columns: &'a HashMap<String, usize>,
    record: &'a csv::ByteRecord,
}

impl<'a> Row<'a> {
    pub fn get(&self, name: &str) -> Option<Cow<'a, str>> {
        let index = *self.columns.get(name)?;
        let field = self.record.get(index)?;
        Some(match std::str::from_utf8(field) {
            Ok(value) => Cow::Borrowed(value),
            Err(_) => Cow::Owned(String::from_utf8_lossy(field).into_owned()),
        })
    }

    pub fn non_empty(&self, name: &str) -> Option<Cow<'a, str>> {
        self.get(name).filter(|value| !value.is_empty())
    }

    pub fn required(&self, name: &str) -> Cow<'a, str> {
        self.get(name).unwrap_or(Cow::Borrowed(""))
    }
}

fn max_rows(file_name: &str) -> usize {
    match file_name {
        "agency.txt" => 10_000,
        "calendar.txt" => 100_000,
        "calendar_dates.txt" => 2_000_000,
        "routes.txt" => 50_000,
        "shapes.txt" => 50_000_000,
        "stop_times.txt" => 40_000_000,
        "stops.txt" => 500_000,
        "trips.txt" => 2_000_000,
        _ => 2_000_000,
    }
}

pub fn has_file(archive: &mut ZipArchive<File>, file_name: &str) -> bool {
    archive.index_for_name(file_name).is_some()
}

pub fn read_csv(
    archive: &mut ZipArchive<File>,
    file_name: &str,
    mut on_record: impl FnMut(&Row) -> Result<()>,
) -> Result<()> {
    let entry = archive.by_name(file_name).with_context(|| format!("'{file_name}' is missing"))?;
    read_csv_from(entry, file_name, &mut on_record)
}

fn read_csv_from(input: impl Read, file_name: &str, on_record: &mut impl FnMut(&Row) -> Result<()>) -> Result<()> {
    let mut reader =
        csv::ReaderBuilder::new().has_headers(true).flexible(true).buffer_capacity(1 << 16).from_reader(input);
    let headers = reader.byte_headers()?.clone();
    let mut columns = HashMap::new();
    for (index, header) in headers.iter().enumerate() {
        let name = String::from_utf8_lossy(header);
        let name = name.trim_start_matches('\u{feff}');
        columns.entry(name.to_owned()).or_insert(index);
    }

    let limit = max_rows(file_name);
    let mut record = csv::ByteRecord::new();
    let mut count = 0usize;
    while reader.read_byte_record(&mut record)? {
        if record.len() == 1 && record.get(0).is_some_and(|field| field.is_empty()) {
            continue;
        }
        count += 1;
        if count > limit {
            bail!("'{file_name}' has more than {limit} rows.");
        }
        on_record(&Row { columns: &columns, record: &record })?;
    }
    Ok(())
}
