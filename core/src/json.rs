use serde_json::{Map, Value};

pub type Obj = Map<String, Value>;

pub fn content(v: &Value) -> Option<String> {
    match v {
        Value::String(s) => Some(s.clone()),
        Value::Number(n) => Some(n.to_string()),
        Value::Bool(b) => Some(b.to_string()),
        _ => None,
    }
}

pub fn content_of(o: &Obj, key: &str) -> Option<String> {
    o.get(key).and_then(content)
}

pub fn str_of(o: &Obj, key: &str) -> Option<String> {
    content_of(o, key).filter(|s| !s.trim().is_empty())
}

pub fn long_of(o: &Obj, key: &str) -> Option<i64> {
    o.get(key).and_then(as_long)
}

pub fn as_long(v: &Value) -> Option<i64> {
    match v {
        Value::Number(n) => n.as_i64().or_else(|| n.as_u64().and_then(|u| i64::try_from(u).ok())),
        Value::String(s) => parse_long(s),
        _ => None,
    }
}

pub fn parse_long(s: &str) -> Option<i64> {
    let t = s.strip_prefix('+').filter(|r| !r.starts_with(['+', '-'])).unwrap_or(s);
    t.parse().ok()
}

pub fn int_of(o: &Obj, key: &str) -> Option<i32> {
    long_of(o, key).and_then(|v| i32::try_from(v).ok())
}

pub fn double_of(o: &Obj, key: &str) -> Option<f64> {
    match o.get(key)? {
        Value::Number(n) => n.as_f64(),
        Value::String(s) => s.trim().parse().ok(),
        _ => None,
    }
}

pub fn bool_opt(o: &Obj, key: &str) -> Option<bool> {
    match o.get(key)? {
        Value::Bool(b) => Some(*b),
        Value::String(s) if s == "true" => Some(true),
        Value::String(s) if s == "false" => Some(false),
        _ => None,
    }
}

pub fn bool_of(o: &Obj, key: &str) -> bool {
    bool_opt(o, key).unwrap_or(false)
}

pub fn arr_of<'a>(o: &'a Obj, key: &str) -> &'a [Value] {
    match o.get(key) {
        Some(Value::Array(a)) => a,
        _ => &[],
    }
}

pub fn obj_of<'a>(o: &'a Obj, key: &str) -> Option<&'a Obj> {
    o.get(key).and_then(Value::as_object)
}

pub fn objects(a: &[Value]) -> impl Iterator<Item = &Obj> {
    a.iter().filter_map(Value::as_object)
}
