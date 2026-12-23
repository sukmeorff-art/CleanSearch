// CleanSearch Native Windows Desktop Edition (Strict C# 5.0 for built-in Windows csc.exe)
// Zero external dependencies. Compiles in ~2 seconds on Windows 10/11 into a standalone CleanSearch.exe.

using System;
using System.Collections;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing;
using System.Globalization;
using System.IO;
using System.IO.Compression;
using System.Linq;
using System.Net;
using System.Speech.Synthesis;
using System.Text;
using System.Text.RegularExpressions;
using System.Threading;
using System.Threading.Tasks;
using System.Web.Script.Serialization;
using System.Windows.Forms;

namespace CleanSearchWindows
{
    public class RawResult
    {
        public string Title = "";
        public string Url = "";
        public string Content = "";
        public List<string> Engines = new List<string>();
        public Dictionary<string, int> EngineRanks = new Dictionary<string, int>();
        public string PublishedDate = "";
    }

    public class ScoreBreakdown
    {
        public double Bm25f;
        public double Rrf;
        public double HmmLm;
        public double CharNgram;
        public double Phonetic;
        public double RocchioDelta;
        public double CalibratedProb;
        public double FinalScore;
        public int MatchedTerms;
        public int TotalTerms;
        public int RankDelta;
        public string Tier = "Match";
    }

    public class RankedResult
    {
        public string Id = "";
        public string Title = "";
        public string Url = "";
        public string Domain = "";
        public string Extension = "";
        public string Content = "";
        public string NetworkScope = "clearnet";
        public string OnionVersion = "";
        public string NoiseTag = "";
        public List<string> Engines = new List<string>();
        public ScoreBreakdown Score = new ScoreBreakdown();
    }

    public class AssetItem
    {
        public string Url = "";
        public string FileName = "";
        public string Extension = "html";
        public string Category = "HTML";
        public string SourceTag = "a";
        public string Domain = "";
        public string AnchorText = "";
        public int DiscoveredOrder = 0;
    }

    public class RankDiffSummary
    {
        public double KendallTau = 1.0;
        public int MovedUp;
        public int MovedDown;
    }

    public class TopicMonitor
    {
        public string Id = "";
        public string Name = "";
        public string QueryOrUrl = "";
        public double Threshold = 0.45;
        public int MatchCount = 0;
    }

    public class BookmarkItem
    {
        public string Url = "";
        public string Title = "";
        public string Domain = "";
    }

    public static class FileCatalogUtil
    {
        private static readonly HashSet<string> HtmlExts = new HashSet<string>(StringComparer.OrdinalIgnoreCase)
        { "html","htm","xhtml","shtml","mhtml","php","asp","aspx","jsp","cfm" };
        private static readonly HashSet<string> ScriptExts = new HashSet<string>(StringComparer.OrdinalIgnoreCase)
        { "js","mjs","cjs","ts","mts","cts","jsx","tsx","wasm","coffee","vue","svelte" };
        private static readonly HashSet<string> StyleExts = new HashSet<string>(StringComparer.OrdinalIgnoreCase)
        { "css","scss","sass","less","styl" };
        private static readonly HashSet<string> DataExts = new HashSet<string>(StringComparer.OrdinalIgnoreCase)
        { "json","jsonld","geojson","map","xml","xsl","xslt","yaml","yml","toml","ini","cfg","conf","env","csv","tsv","sql","graphql","rss","atom","webmanifest","manifest","har","log","properties" };
        private static readonly HashSet<string> DocExts = new HashSet<string>(StringComparer.OrdinalIgnoreCase)
        { "pdf","doc","docx","ppt","pptx","xls","xlsx","epub","mobi","txt","md","markdown","rst","rtf","odt","ods","odp","tex","latex","ps" };
        private static readonly HashSet<string> MediaExts = new HashSet<string>(StringComparer.OrdinalIgnoreCase)
        { "png","jpg","jpeg","webp","gif","svg","ico","avif","bmp","tif","tiff","heic","psd","mp3","wav","ogg","oga","flac","m4a","aac","opus","weba","mp4","webm","mov","avi","mkv","m4v","ogv","m3u8","woff","woff2","ttf","otf","eot" };
        private static readonly HashSet<string> ArchiveExts = new HashSet<string>(StringComparer.OrdinalIgnoreCase)
        { "zip","tar","gz","tgz","bz2","tbz2","xz","txz","7z","rar","zst","iso","dmg","pkg","deb","rpm","apk","aab","exe","msi","bat","ps1","sh","bin","jar","war","whl","nupkg" };

        private static readonly Regex ExtRx = new Regex("\\.([a-z0-9]{1,10})(?:$|[?#])", RegexOptions.IgnoreCase | RegexOptions.Compiled);
        private static readonly Regex ScriptSrcRx = new Regex("<script\\b[^>]*\\bsrc\\s*=\\s*[\"']([^\"']+)[\"']", RegexOptions.IgnoreCase | RegexOptions.Compiled);
        private static readonly Regex LinkTagRx = new Regex("<link\\b([^>]+)>", RegexOptions.IgnoreCase | RegexOptions.Compiled);
        private static readonly Regex ImgTagRx = new Regex("<img\\b([^>]+)>", RegexOptions.IgnoreCase | RegexOptions.Compiled);
        private static readonly Regex SourceTagRx = new Regex("<source\\b([^>]+)>", RegexOptions.IgnoreCase | RegexOptions.Compiled);
        private static readonly Regex MediaSrcRx = new Regex("<(video|audio|iframe|embed)\\b[^>]*\\bsrc\\s*=\\s*[\"']([^\"']+)[\"']", RegexOptions.IgnoreCase | RegexOptions.Compiled);
        private static readonly Regex VideoPosterRx = new Regex("<video\\b[^>]*\\bposter\\s*=\\s*[\"']([^\"']+)[\"']", RegexOptions.IgnoreCase | RegexOptions.Compiled);
        private static readonly Regex ObjectDataRx = new Regex("<object\\b[^>]*\\bdata\\s*=\\s*[\"']([^\"']+)[\"']", RegexOptions.IgnoreCase | RegexOptions.Compiled);
        private static readonly Regex StyleBlockRx = new Regex("<style\\b[^>]*>([\\s\\S]*?)</style>", RegexOptions.IgnoreCase | RegexOptions.Compiled);
        private static readonly Regex CssImportRx = new Regex("@import\\s+(?:url\\(\\s*)?[\"']([^\"')]+)[\"']", RegexOptions.IgnoreCase | RegexOptions.Compiled);
        private static readonly Regex CssUrlRx = new Regex("url\\(\\s*[\"']?([^\"')]+)[\"']?\\s*\\)", RegexOptions.IgnoreCase | RegexOptions.Compiled);
        private static readonly Regex AllAnchorRx = new Regex("<a\\b[^>]*\\bhref\\s*=\\s*[\"']([^\"'#][^\"']*)[\"'][^>]*>([\\s\\S]*?)</a>", RegexOptions.IgnoreCase | RegexOptions.Compiled);
        private static readonly Regex AttrHrefRx = new Regex("\\bhref\\s*=\\s*[\"']([^\"']+)[\"']", RegexOptions.IgnoreCase | RegexOptions.Compiled);
        private static readonly Regex AttrRelRx = new Regex("\\brel\\s*=\\s*[\"']([^\"']+)[\"']", RegexOptions.IgnoreCase | RegexOptions.Compiled);
        private static readonly Regex AttrAsRx = new Regex("\\bas\\s*=\\s*[\"']([^\"']+)[\"']", RegexOptions.IgnoreCase | RegexOptions.Compiled);
        private static readonly Regex AttrTypeRx = new Regex("\\btype\\s*=\\s*[\"']([^\"']+)[\"']", RegexOptions.IgnoreCase | RegexOptions.Compiled);
        private static readonly Regex AttrSrcRx = new Regex("\\b(?:data-)?src\\s*=\\s*[\"']([^\"']+)[\"']", RegexOptions.IgnoreCase | RegexOptions.Compiled);
        private static readonly Regex AttrSrcSetRx = new Regex("\\b(?:data-)?srcset\\s*=\\s*[\"']([^\"']+)[\"']", RegexOptions.IgnoreCase | RegexOptions.Compiled);
        private static readonly Regex AttrAltRx = new Regex("\\balt\\s*=\\s*[\"']([^\"']*)[\"']", RegexOptions.IgnoreCase | RegexOptions.Compiled);
        private static readonly Regex StripTagRx = new Regex("<[^>]+>", RegexOptions.Compiled);
        private static readonly Regex SanitizeRx = new Regex("[^a-zA-Z0-9._-]", RegexOptions.Compiled);

        public static readonly string[] CategoryOrder = new string[] { "HTML", "JS/TS", "CSS", "Data", "Docs", "Media", "Archives", "Other" };

        public static int CategoryRank(string cat)
        {
            for (int i = 0; i < CategoryOrder.Length; i++)
            {
                if (string.Equals(CategoryOrder[i], cat, StringComparison.OrdinalIgnoreCase)) return i;
            }
            return 99;
        }

        public static bool IsKnownExtension(string ext)
        {
            if (string.IsNullOrEmpty(ext)) return false;
            return HtmlExts.Contains(ext) || ScriptExts.Contains(ext) || StyleExts.Contains(ext) ||
                   DataExts.Contains(ext) || DocExts.Contains(ext) || MediaExts.Contains(ext) || ArchiveExts.Contains(ext);
        }

        public static string DetectExtension(string url)
        {
            if (string.IsNullOrEmpty(url)) return null;
            string clean = url;
            int h = clean.IndexOf('#'); if (h >= 0) clean = clean.Substring(0, h);
            int q = clean.IndexOf('?'); if (q >= 0) clean = clean.Substring(0, q);
            int slash = clean.LastIndexOf('/');
            string seg = slash >= 0 ? clean.Substring(slash + 1) : clean;
            Match m = ExtRx.Match(seg);
            if (!m.Success) return null;
            string ext = m.Groups[1].Value.ToLowerInvariant();
            return IsKnownExtension(ext) ? ext : null;
        }

        public static string InferExtension(string url, string sourceTag)
        {
            string d = DetectExtension(url);
            if (d != null) return d;
            string lowerUrl = (url ?? "").ToLowerInvariant();
            if (lowerUrl.Contains("/pdf/") || lowerUrl.Contains("format=pdf")) return "pdf";
            if (lowerUrl.Contains("format=json")) return "json";
            if (lowerUrl.Contains("format=xml") || lowerUrl.Contains("/rss") || lowerUrl.Contains("/feed")) return "xml";
            if (lowerUrl.Contains("format=csv")) return "csv";
            string tag = (sourceTag ?? "").ToLowerInvariant();
            if (tag == "script") return "js";
            if (tag == "stylesheet" || tag == "css-import") return "css";
            if (tag == "img" || tag == "source-img") return "png";
            if (tag == "font") return "woff2";
            if (tag == "audio" || tag == "source-audio") return "mp3";
            if (tag == "video" || tag == "source-video") return "mp4";
            if (tag == "manifest") return "json";
            if (tag == "feed") return "xml";
            if (tag == "icon") return "ico";
            return "html";
        }

        public static string Categorize(string ext, string sourceTag)
        {
            string e = (ext ?? "").TrimStart('.').ToLowerInvariant();
            if (ScriptExts.Contains(e)) return "JS/TS";
            if (StyleExts.Contains(e)) return "CSS";
            if (HtmlExts.Contains(e)) return "HTML";
            if (DataExts.Contains(e)) return "Data";
            if (DocExts.Contains(e)) return "Docs";
            if (ArchiveExts.Contains(e)) return "Archives";
            if (MediaExts.Contains(e)) return "Media";
            string t = (sourceTag ?? "").ToLowerInvariant();
            if (t == "script") return "JS/TS";
            if (t == "stylesheet" || t == "css-import") return "CSS";
            if (t == "img" || t == "font" || t == "video" || t == "audio" || t == "icon" || t == "style-url") return "Media";
            if (t == "a" || t == "iframe" || t == "page-html") return "HTML";
            return "Other";
        }

        public static string SuggestFileName(string url, string fallbackExt)
        {
            string path = "";
            Uri u;
            if (Uri.TryCreate(url, UriKind.Absolute, out u))
            {
                path = u.AbsolutePath ?? "";
            }
            string seg = path.TrimEnd('/');
            int slash = seg.LastIndexOf('/');
            if (slash >= 0) seg = seg.Substring(slash + 1);
            seg = seg.Trim();
            string ext = DetectExtension(url);
            if (string.IsNullOrEmpty(ext)) ext = string.IsNullOrEmpty(fallbackExt) ? "html" : fallbackExt.TrimStart('.').ToLowerInvariant();
            string baseName = string.IsNullOrEmpty(seg) ? (TextUtil.ExtractHost(url) + "_index") : seg;
            string clean = SanitizeRx.Replace(baseName, "_").Trim('_');
            if (clean.Length > 96) clean = clean.Substring(0, 96);
            if (string.IsNullOrEmpty(clean)) clean = "file";
            return clean.Contains(".") ? clean : (clean + "." + ext);
        }

        public static List<AssetItem> ExtractAllWebAssets(string html, string baseUrl, int maxItems)
        {
            var items = new List<AssetItem>();
            if (string.IsNullOrEmpty(baseUrl)) return items;
            Uri baseUri;
            Uri.TryCreate(baseUrl, UriKind.Absolute, out baseUri);
            var seen = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
            int order = 0;

            Action<string, string, string, string> addAsset = delegate(string rawUrl, string sourceTag, string label, string extHint)
            {
                if (items.Count >= maxItems) return;
                if (string.IsNullOrWhiteSpace(rawUrl)) return;
                string trimmed = rawUrl.Trim();
                if (trimmed.StartsWith("data:", StringComparison.OrdinalIgnoreCase) ||
                    trimmed.StartsWith("javascript:", StringComparison.OrdinalIgnoreCase) ||
                    trimmed.StartsWith("mailto:", StringComparison.OrdinalIgnoreCase) ||
                    trimmed.StartsWith("tel:", StringComparison.OrdinalIgnoreCase) ||
                    trimmed.StartsWith("blob:", StringComparison.OrdinalIgnoreCase) ||
                    trimmed.StartsWith("#")) return;

                string abs = null;
                if (trimmed.StartsWith("http://", StringComparison.OrdinalIgnoreCase) || trimmed.StartsWith("https://", StringComparison.OrdinalIgnoreCase))
                {
                    abs = trimmed;
                }
                else if (trimmed.StartsWith("//"))
                {
                    abs = "https:" + trimmed;
                }
                else if (baseUri != null)
                {
                    Uri res;
                    if (Uri.TryCreate(baseUri, trimmed, out res)) abs = res.AbsoluteUri;
                }
                string safe = TextUtil.SafeUrl(abs);
                if (safe == null) return;
                string canon = TextUtil.CanonicalUrl(safe);
                if (!seen.Add(canon)) return;

                string ext = DetectExtension(safe);
                if (ext == null) ext = string.IsNullOrEmpty(extHint) ? InferExtension(safe, sourceTag) : extHint.ToLowerInvariant();
                string cat = Categorize(ext, sourceTag);
                var item = new AssetItem();
                item.Url = safe;
                item.Extension = ext;
                item.Category = cat;
                item.SourceTag = sourceTag;
                item.FileName = SuggestFileName(safe, ext);
                item.Domain = TextUtil.ExtractHost(safe);
                item.AnchorText = label != null ? (label.Length > 120 ? label.Substring(0, 120) : label.Trim()) : "";
                item.DiscoveredOrder = order++;
                items.Add(item);
            };

            // 0. Always include the fetched page HTML itself
            addAsset(baseUrl, "page-html", "Current Page HTML", "html");
            if (string.IsNullOrEmpty(html)) return items;

            // 1. <script src>
            foreach (Match m in ScriptSrcRx.Matches(html))
                addAsset(m.Groups[1].Value, "script", "JavaScript asset", "js");

            // 2. <link ...>
            foreach (Match m in LinkTagRx.Matches(html))
            {
                string attrs = m.Groups[1].Value;
                Match hm = AttrHrefRx.Match(attrs);
                if (!hm.Success) continue;
                string rel = AttrRelRx.Match(attrs).Success ? AttrRelRx.Match(attrs).Groups[1].Value.ToLowerInvariant() : "";
                string asT = AttrAsRx.Match(attrs).Success ? AttrAsRx.Match(attrs).Groups[1].Value.ToLowerInvariant() : "";
                string mT = AttrTypeRx.Match(attrs).Success ? AttrTypeRx.Match(attrs).Groups[1].Value.ToLowerInvariant() : "";
                string tag = "link";
                string hint = null;
                if (rel.Contains("stylesheet") || asT == "style" || mT.Contains("css")) { tag = "stylesheet"; hint = "css"; }
                else if (asT == "script" || mT.Contains("javascript")) { tag = "script"; hint = "js"; }
                else if (asT == "font" || mT.Contains("font")) { tag = "font"; hint = "woff2"; }
                else if (rel.Contains("icon")) { tag = "icon"; hint = "ico"; }
                else if (rel.Contains("manifest")) { tag = "manifest"; hint = "json"; }
                else if (mT.Contains("rss") || mT.Contains("atom") || mT.Contains("xml")) { tag = "feed"; hint = "xml"; }
                else if (rel.Contains("canonical") || rel.Contains("alternate")) { tag = "link"; hint = "html"; }
                addAsset(hm.Groups[1].Value, tag, string.IsNullOrEmpty(rel) ? asT : rel, hint);
            }

            // 3. Inline <style> @import and url(...)
            foreach (Match sm in StyleBlockRx.Matches(html))
            {
                string css = sm.Groups[1].Value;
                foreach (Match im in CssImportRx.Matches(css))
                    addAsset(im.Groups[1].Value, "css-import", "CSS @import", "css");
                foreach (Match um in CssUrlRx.Matches(css))
                    addAsset(um.Groups[1].Value, "style-url", "CSS url() resource", null);
            }

            // 4. <img src/srcset>
            foreach (Match im in ImgTagRx.Matches(html))
            {
                string attrs = im.Groups[1].Value;
                string alt = AttrAltRx.Match(attrs).Success ? AttrAltRx.Match(attrs).Groups[1].Value : "";
                Match sm = AttrSrcRx.Match(attrs);
                if (sm.Success) addAsset(sm.Groups[1].Value, "img", alt, null);
                Match ssm = AttrSrcSetRx.Match(attrs);
                if (ssm.Success)
                {
                    string[] parts = ssm.Groups[1].Value.Split(',');
                    for (int p = 0; p < parts.Length; p++)
                    {
                        string u = parts[p].Trim().Split(new char[] { ' ', '\t' }, 2)[0];
                        if (!string.IsNullOrEmpty(u)) addAsset(u, "img", alt, null);
                    }
                }
            }

            // 5. <source src/srcset>
            foreach (Match sm in SourceTagRx.Matches(html))
            {
                string attrs = sm.Groups[1].Value;
                string mt = AttrTypeRx.Match(attrs).Success ? AttrTypeRx.Match(attrs).Groups[1].Value.ToLowerInvariant() : "";
                string tag = mt.StartsWith("video/") ? "source-video" : (mt.StartsWith("audio/") ? "source-audio" : "source-img");
                Match srcM = AttrSrcRx.Match(attrs);
                if (srcM.Success) addAsset(srcM.Groups[1].Value, tag, "", null);
            }

            // 6. <video>, <audio>, <iframe>, <embed>, <object data>
            foreach (Match mm in MediaSrcRx.Matches(html))
                addAsset(mm.Groups[2].Value, mm.Groups[1].Value.ToLowerInvariant(), mm.Groups[1].Value.ToUpperInvariant(), null);
            foreach (Match pm in VideoPosterRx.Matches(html))
                addAsset(pm.Groups[1].Value, "img", "video poster", null);
            foreach (Match om in ObjectDataRx.Matches(html))
                addAsset(om.Groups[1].Value, "object", "embedded object", null);

            // 7. ALL <a href> hyperlinks
            foreach (Match am in AllAnchorRx.Matches(html))
            {
                string text = StripTagRx.Replace(am.Groups[2].Value, " ");
                text = TextUtil.DecodeHtml(text);
                text = Regex.Replace(text, "\\s+", " ").Trim();
                addAsset(am.Groups[1].Value, "a", text, null);
            }
            return items;
        }

        public static List<AssetItem> FromRawResults(List<RawResult> results)
        {
            var outList = new List<AssetItem>();
            var seen = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
            for (int i = 0; i < results.Count; i++)
            {
                string safe = TextUtil.SafeUrl(results[i].Url);
                if (safe == null) continue;
                string canon = TextUtil.CanonicalUrl(safe);
                if (!seen.Add(canon)) continue;
                string ext = InferExtension(safe, "a");
                var item = new AssetItem();
                item.Url = safe;
                item.Extension = ext;
                item.Category = Categorize(ext, "a");
                item.SourceTag = "result";
                item.FileName = SuggestFileName(safe, ext);
                item.Domain = TextUtil.ExtractHost(safe);
                item.AnchorText = results[i].Title;
                item.DiscoveredOrder = i;
                outList.Add(item);
            }
            return outList;
        }

        public static string ToCsv(List<AssetItem> items)
        {
            var sb = new StringBuilder();
            sb.AppendLine("filename,extension,category,source_tag,domain,anchor_text,url");
            for (int i = 0; i < items.Count; i++)
            {
                AssetItem a = items[i];
                sb.AppendLine(string.Format(CultureInfo.InvariantCulture, "{0},{1},{2},{3},{4},{5},{6}",
                    CsvEsc(a.FileName), CsvEsc(a.Extension), CsvEsc(a.Category),
                    CsvEsc(a.SourceTag), CsvEsc(a.Domain), CsvEsc(a.AnchorText), CsvEsc(a.Url)));
            }
            return sb.ToString();
        }

        private static string CsvEsc(string s)
        {
            string val = (s ?? "").Replace("\"", "\"\"").Replace("\n", " ").Replace("\r", " ");
            return "\"" + val + "\"";
        }

        public static string SanitizePathSegment(string s)
        {
            string clean = SanitizeRx.Replace(s ?? "item", "_").Trim('_');
            return string.IsNullOrEmpty(clean) ? "item" : clean;
        }
    }

    public static class TextUtil
    {
        public static readonly HashSet<string> Stopwords = new HashSet<string>(StringComparer.OrdinalIgnoreCase)
        {
            "the","and","for","with","that","this","from","into","have","been","were","will","your","about",
            "more","when","what","which","their","there","they","them","than","then","also","such","only",
            "over","most","some","many","each","very","just","like","does","using","used","based","between",
            "through","during","after","before","where","while","could","would","should","other","these","those"
        };

        private static readonly Regex TokenRx = new Regex("[a-z0-9]+", RegexOptions.Compiled);
        private static readonly Regex TagRx = new Regex("<[^>]+>", RegexOptions.Compiled);
        private static readonly Regex ScriptStyleRx = new Regex("<(script|style|noscript)[^>]*>[\\s\\S]*?</\\1>", RegexOptions.IgnoreCase | RegexOptions.Compiled);
        private static readonly Regex WhitespaceRx = new Regex("\\s+", RegexOptions.Compiled);
        private static readonly Regex TitleRx = new Regex("<title[^>]*>([\\s\\S]*?)</title>", RegexOptions.IgnoreCase | RegexOptions.Compiled);
        private static readonly Regex LinkRx = new Regex("<a\\s+[^>]*href\\s*=\\s*[\"']([^\"'#]+)[\"'][^>]*>([\\s\\S]*?)</a>", RegexOptions.IgnoreCase | RegexOptions.Compiled);
        private static readonly Regex ParaRx = new Regex("<(p|li|h1|h2|h3)[^>]*>([\\s\\S]*?)</\\1>", RegexOptions.IgnoreCase | RegexOptions.Compiled);

        public static List<string> Tokenize(string text)
        {
            var list = new List<string>();
            if (string.IsNullOrEmpty(text)) return list;
            MatchCollection matches = TokenRx.Matches(text.ToLowerInvariant());
            for (int i = 0; i < matches.Count; i++)
            {
                string val = matches[i].Value;
                if (val.Length >= 2) list.Add(val);
            }
            return list;
        }

        public static string ExtractHost(string url)
        {
            try
            {
                Uri u = new Uri(url);
                return u.Host.ToLowerInvariant();
            }
            catch
            {
                return "";
            }
        }

        public static string CanonicalUrl(string url)
        {
            if (string.IsNullOrEmpty(url)) return "";
            string s = url.Trim().ToLowerInvariant();
            int hash = s.IndexOf('#');
            if (hash >= 0) s = s.Substring(0, hash);
            if (s.EndsWith("/")) s = s.Substring(0, s.Length - 1);
            return s;
        }

        public static string SafeUrl(string raw)
        {
            if (string.IsNullOrWhiteSpace(raw)) return null;
            string s = raw.Trim();
            Uri u;
            if (Uri.TryCreate(s, UriKind.Absolute, out u))
            {
                if (u.Scheme == Uri.UriSchemeHttp || u.Scheme == Uri.UriSchemeHttps)
                {
                    return u.AbsoluteUri;
                }
            }
            return null;
        }

        public static string DetectDirectUrl(string input, out string inPageQuery)
        {
            inPageQuery = "";
            if (string.IsNullOrWhiteSpace(input)) return null;
            string trimmed = input.Trim();
            string[] parts = trimmed.Split(new char[] { ' ', '\t' }, 2, StringSplitOptions.RemoveEmptyEntries);
            string first = parts[0];
            if (parts.Length > 1) inPageQuery = parts[1].Trim();

            if (first.StartsWith("http://", StringComparison.OrdinalIgnoreCase) ||
                first.StartsWith("https://", StringComparison.OrdinalIgnoreCase))
            {
                return SafeUrl(first);
            }
            if (first.Contains(".") && !first.Contains(":") && !first.StartsWith("\""))
            {
                string lower = first.ToLowerInvariant();
                if (Regex.IsMatch(lower, "^[a-z0-9.-]+\\.(com|org|net|edu|gov|io|dev|ai|co|uk|de|fr|jp|wiki|news)(/.*)?$"))
                {
                    return SafeUrl("https://" + first);
                }
            }
            return null;
        }

        public static string DecodeHtml(string s)
        {
            if (string.IsNullOrEmpty(s)) return "";
            return s.Replace("&amp;", "&")
                    .Replace("&lt;", "<")
                    .Replace("&gt;", ">")
                    .Replace("&quot;", "\"")
                    .Replace("&#39;", "'")
                    .Replace("&nbsp;", " ");
        }

        public static string StripHtml(string html)
        {
            if (string.IsNullOrEmpty(html)) return "";
            string cleaned = ScriptStyleRx.Replace(html, " ");
            cleaned = TagRx.Replace(cleaned, " ");
            cleaned = DecodeHtml(cleaned);
            return WhitespaceRx.Replace(cleaned, " ").Trim();
        }

        public static List<RawResult> ParseHtmlPage(string baseUrl, string html)
        {
            var results = new List<RawResult>();
            Uri baseUri;
            Uri.TryCreate(baseUrl, UriKind.Absolute, out baseUri);

            string title = baseUrl;
            Match tm = TitleRx.Match(html);
            if (tm.Success)
            {
                string t = StripHtml(tm.Groups[1].Value);
                if (!string.IsNullOrWhiteSpace(t)) title = t;
            }

            var paras = new List<string>();
            MatchCollection pm = ParaRx.Matches(ScriptStyleRx.Replace(html, " "));
            for (int i = 0; i < pm.Count && paras.Count < 8; i++)
            {
                string text = StripHtml(pm[i].Groups[2].Value);
                if (text.Length >= 40) paras.Add(text);
            }

            string summary = paras.Count > 0 ? string.Join(" ", paras.Take(3).ToArray()) : StripHtml(html);
            if (summary.Length > 500) summary = summary.Substring(0, 500);

            var mainRes = new RawResult();
            mainRes.Title = title;
            mainRes.Url = baseUrl;
            mainRes.Content = summary;
            mainRes.Engines.Add("direct-url");
            mainRes.EngineRanks["direct-url"] = 1;
            results.Add(mainRes);

            // Add readable sections as rankable passages
            for (int i = 0; i < paras.Count && i < 6; i++)
            {
                var sec = new RawResult();
                sec.Title = title + " — Section " + (i + 1);
                sec.Url = baseUrl + "#section-" + (i + 1);
                sec.Content = paras[i].Length > 360 ? paras[i].Substring(0, 360) : paras[i];
                sec.Engines.Add("direct-section");
                sec.EngineRanks["direct-section"] = i + 2;
                results.Add(sec);
            }

            // Extract outbound/internal links
            var seen = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
            seen.Add(CanonicalUrl(baseUrl));
            MatchCollection lm = LinkRx.Matches(html);
            int addedLinks = 0;
            for (int i = 0; i < lm.Count && addedLinks < 20; i++)
            {
                string href = lm[i].Groups[1].Value.Trim();
                string anchor = StripHtml(lm[i].Groups[2].Value);
                if (anchor.Length < 4) continue;
                Uri resolved;
                if (baseUri != null && Uri.TryCreate(baseUri, href, out resolved))
                {
                    if (resolved.Scheme != Uri.UriSchemeHttp && resolved.Scheme != Uri.UriSchemeHttps) continue;
                    string abs = resolved.AbsoluteUri;
                    string canon = CanonicalUrl(abs);
                    if (seen.Add(canon))
                    {
                        var lr = new RawResult();
                        lr.Title = anchor.Length > 120 ? anchor.Substring(0, 120) : anchor;
                        lr.Url = abs;
                        lr.Content = "Linked from " + title + " (" + resolved.Host + ")";
                        lr.Engines.Add("direct-link");
                        lr.EngineRanks["direct-link"] = addedLinks + 3;
                        results.Add(lr);
                        addedLinks++;
                    }
                }
            }
            return results;
        }

        public static string MetaphoneLite(string word)
        {
            if (string.IsNullOrEmpty(word)) return "";
            var sb = new StringBuilder();
            string lower = word.ToLowerInvariant();
            for (int i = 0; i < lower.Length; i++)
            {
                char c = lower[i];
                if (c >= 'a' && c <= 'z') sb.Append(c);
            }
            string s = sb.ToString();
            if (s.Length < 2) return s;

            if (s.StartsWith("kn") || s.StartsWith("gn") || s.StartsWith("pn") || s.StartsWith("wr")) s = s.Substring(1);
            else if (s.StartsWith("x")) s = "s" + s.Substring(1);

            s = s.Replace("tion", "xn").Replace("sion", "xn").Replace("tch", "x").Replace("sch", "sk")
                 .Replace("ph", "f").Replace("gh", "f").Replace("ck", "k").Replace("qu", "kw")
                 .Replace("sh", "x").Replace("ch", "x").Replace("th", "0").Replace("dg", "j");

            var outSb = new StringBuilder();
            char prev = '\0';
            for (int i = 0; i < s.Length && outSb.Length < 6; i++)
            {
                char ch = s[i];
                char mapped = '\0';
                if (ch == 'a' || ch == 'e' || ch == 'i' || ch == 'o' || ch == 'u' || ch == 'y')
                {
                    mapped = (i == 0) ? 'a' : '\0';
                }
                else if (ch == 'c')
                {
                    char next = (i + 1 < s.Length) ? s[i + 1] : '\0';
                    mapped = (next == 'e' || next == 'i' || next == 'y') ? 's' : 'k';
                }
                else if (ch == 'g')
                {
                    char next = (i + 1 < s.Length) ? s[i + 1] : '\0';
                    mapped = (next == 'e' || next == 'i' || next == 'y') ? 'j' : 'k';
                }
                else if (ch == 'q') mapped = 'k';
                else if (ch == 'z') mapped = 's';
                else if (ch == 'v' || ch == 'f' || ch == 'w') mapped = 'f';
                else if (ch == 'h') mapped = '\0';
                else mapped = ch;

                if (mapped != '\0' && mapped != prev)
                {
                    outSb.Append(mapped);
                    prev = mapped;
                }
            }
            return outSb.ToString();
        }
    }

    public static class CleanSearchEngine
    {
        public static List<RawResult> DemoResults()
        {
            return new List<RawResult>
            {
                MakeDemo(
                    "Comparing BM25F and Reciprocal Rank Fusion in Hybrid Search Architectures",
                    "https://arxiv.org/abs/2402.08912",
                    "A comprehensive benchmark comparing BM25F field-weighted lexical scoring with Reciprocal Rank Fusion (RRF) and minimum-span proximity across modern metasearch architectures.",
                    new string[] { "google", "duckduckgo", "brave", "qwant" },
                    new int[] { 1, 2, 1, 3 }),
                MakeDemo(
                    "BBN at TREC-7: Hidden Markov Models and Dirichlet Language Modeling",
                    "https://trec.nist.gov/pubs/trec7/papers/bbn.pdf",
                    "Statistical Hidden Markov retrieval models with Dirichlet prior smoothing outperform standard tf-idf baselines across ad-hoc retrieval and spoken document collections.",
                    new string[] { "arxiv", "google" },
                    new int[] { 1, 3 }),
                MakeDemo(
                    "Practical Guide to BM25F Field Weighting & Query Coverage",
                    "https://engineering.searchlab.io/bm25f-field-weighting-guide",
                    "How to tune k1, field length normalization b, and query coverage AND-ness multipliers so titles and URL paths outrank keyword-stuffed spam snippets in search ranking.",
                    new string[] { "brave", "duckduckgo" },
                    new int[] { 2, 1 }),
                MakeDemo(
                    "CLARIT Adaptive Filtering and Threshold Calibration Optimization",
                    "https://clarit.example.org/adaptive-filtering-thresholds",
                    "Logistic score calibration estimates document relevance probability P(rel|s) and adapts dissemination thresholds tau* dynamically using relevance feedback.",
                    new string[] { "google", "qwant" },
                    new int[] { 2, 2 }),
                MakeDemo(
                    "Maximal Marginal Relevance (MMR) for Domain Diversity in Search",
                    "https://engineering.searchlab.io/mmr-domain-diversity-reranking",
                    "Preventing a single high-authority domain from dominating the top 10 results using greedy MMR selection and diminishing per-domain multipliers in hybrid search pipelines.",
                    new string[] { "brave", "google" },
                    new int[] { 3, 4 }),
                MakeDemo(
                    "Reciprocal Rank Fusion Outperforms Condorcet and Individual Rank Systems",
                    "https://plg.uwaterloo.ca/~gvcormac/cormacksigir09-rrf.pdf",
                    "Foundational SIGIR paper introducing RRF (1 / (60 + rank)) for fusing rankings from heterogeneous search engines without requiring calibrated score distributions.",
                    new string[] { "google", "duckduckgo" },
                    new int[] { 3, 4 }),
                MakeDemo(
                    "Johns Hopkins Hybrid Character N-Gram Matching for OCR and Speech Retrieval",
                    "https://clsp.jhu.edu/trec7-hybrid-ngrams",
                    "Character 4-gram and phonetic matching recover morphological variants, OCR errors, and cross-language cognates in noisy retrieval architectures.",
                    new string[] { "duckduckgo", "qwant" },
                    new int[] { 4, 3 }),
                MakeDemo(
                    "SearXNG Documentation — JSON Search API & Engine Configuration",
                    "https://docs.searxng.org/dev/search_api.html",
                    "Official SearXNG developer guide for querying /search?format=json with categories, time_range, language, safesearch, and inspecting per-engine positions.",
                    new string[] { "google", "qwant", "brave" },
                    new int[] { 2, 1, 4 }),
                MakeDemo("[Ad] Top 10 Best Search Alternatives 2026 - Buy Now",
                    "https://track.example.com/sponsored/click?gclid=demo&aff_id=99&utm_source=ads",
                    "Sponsored post: we may earn a commission when you click affiliate links and promo code deals.",
                    new string[] { "google" },
                    new int[] { 1 }),
                MakeDemo("Top 15 Best Search Tricks - Coupon Code & Deals",
                    "https://retailmenot.com/view/search-deals-coupon",
                    "Discount code and limited time offer for subscriptions. No BM25F analysis.",
                    new string[] { "bing" },
                    new int[] { 6 })
            };
        }

        private static RawResult MakeDemo(string title, string url, string content, string[] engines, int[] ranks)
        {
            var r = new RawResult();
            r.Title = title;
            r.Url = url;
            r.Content = content;
            for (int i = 0; i < engines.Length; i++)
            {
                r.Engines.Add(engines[i]);
                r.EngineRanks[engines[i]] = ranks[i];
            }
            return r;
        }

        public static List<RankedResult> Rank(
            List<RawResult> raw,
            string query,
            bool trec7Mode,
            bool phoneticMode,
            HashSet<string> posFeedback,
            HashSet<string> negFeedback,
            out RankDiffSummary diffSummary,
            out double calibratedThreshold)
        {
            diffSummary = new RankDiffSummary();
            calibratedThreshold = 0.5;
            if (raw == null || raw.Count == 0) return new List<RankedResult>();

            List<string> qTerms = TextUtil.Tokenize(query).Distinct().ToList();
            int n = raw.Count;

            var docTokens = new List<List<string>>(n);
            var titleTokens = new List<List<string>>(n);
            var df = new Dictionary<string, int>();
            var cf = new Dictionary<string, int>();
            long totalCorpusTokens = 0;

            for (int i = 0; i < n; i++)
            {
                var tt = TextUtil.Tokenize(raw[i].Title);
                var ct = TextUtil.Tokenize(raw[i].Content);
                var combined = new List<string>(tt.Count + ct.Count);
                combined.AddRange(tt);
                combined.AddRange(ct);
                titleTokens.Add(tt);
                docTokens.Add(combined);
                totalCorpusTokens += combined.Count;

                var uniq = new HashSet<string>(combined);
                foreach (string t in uniq)
                {
                    int cur;
                    df.TryGetValue(t, out cur);
                    df[t] = cur + 1;
                }
                foreach (string t in combined)
                {
                    int cur;
                    cf.TryGetValue(t, out cur);
                    cf[t] = cur + 1;
                }
            }

            double avgDocLen = Math.Max(1.0, (double)totalCorpusTokens / n);
            double avgTitleLen = Math.Max(1.0, titleTokens.Average(t => (double)t.Count));

            // Rocchio L2-normalized TF-IDF centroids
            double[] rocchio = ComputeRocchio(raw, docTokens, df, posFeedback, negFeedback);

            // Query character 4-grams for JHU Hybrid N-Gram
            var qGrams = ExtractNgrams(query.ToLowerInvariant(), 4);

            // Query phonetic codes
            var qPhon = new List<KeyValuePair<string, string>>();
            foreach (string qt in qTerms)
            {
                if (qt.Length >= 4)
                {
                    string code = TextUtil.MetaphoneLite(qt);
                    if (code.Length >= 2) qPhon.Add(new KeyValuePair<string, string>(qt, code));
                }
            }

            var ranked = new List<RankedResult>(n);
            var baselineScores = new Dictionary<string, double>();

            for (int i = 0; i < n; i++)
            {
                RawResult r = raw[i];
                string id = TextUtil.CanonicalUrl(r.Url);
                var dt = docTokens[i];
                var tt = titleTokens[i];

                // BM25F
                double bm25f = 0.0;
                int matched = 0;
                var docTf = CountMap(dt);
                var titleTf = CountMap(tt);
                foreach (string qt in qTerms)
                {
                    int dtf = 0; docTf.TryGetValue(qt, out dtf);
                    int ttf = 0; titleTf.TryGetValue(qt, out ttf);
                    if (dtf > 0 || ttf > 0) matched++;
                    double weightedTf = (ttf * 3.0 / (1.0 - 0.55 + 0.55 * (tt.Count / avgTitleLen))) +
                                        (dtf * 1.0 / (1.0 - 0.75 + 0.75 * (dt.Count / avgDocLen)));
                    int docFreq = 0; df.TryGetValue(qt, out docFreq);
                    double idf = Math.Log(1.0 + (n - docFreq + 0.5) / (docFreq + 0.5));
                    bm25f += idf * ((weightedTf * 2.35) / (weightedTf + 1.35));
                }

                // RRF
                double rrf = 0.0;
                foreach (var kv in r.EngineRanks)
                {
                    rrf += 60.0 / (60.0 + Math.Max(1, kv.Value));
                }
                if (rrf == 0.0) rrf = 0.5;

                // BBN HMM Language Model (Dirichlet smoothing)
                double hmm = 0.0;
                if (qTerms.Count > 0 && dt.Count > 0)
                {
                    double mu = 25.0;
                    double logSum = 0.0;
                    bool anyHit = false;
                    foreach (string qt in qTerms)
                    {
                        int tf = 0; docTf.TryGetValue(qt, out tf);
                        if (tf > 0) anyHit = true;
                        int coll = 0; cf.TryGetValue(qt, out coll);
                        double pColl = Math.Max(1e-6, (double)coll / Math.Max(1, totalCorpusTokens));
                        double pSmooth = (tf + mu * pColl) / (dt.Count + mu);
                        logSum += Math.Log(Math.Max(1e-9, pSmooth / pColl));
                    }
                    if (anyHit) hmm = Math.Max(0.0, logSum / qTerms.Count);
                }

                // JHU Hybrid Char 4-Gram
                double ngramScore = 0.0;
                if (qGrams.Count > 0)
                {
                    var dGrams = ExtractNgrams((r.Title + " " + r.Content).ToLowerInvariant(), 4);
                    int overlap = 0;
                    foreach (string g in qGrams) if (dGrams.Contains(g)) overlap++;
                    ngramScore = (double)overlap / qGrams.Count;
                }

                // Phonetic SDR/OCR
                double phonScore = 0.0;
                if (phoneticMode && qPhon.Count > 0 && dt.Count > 0)
                {
                    var exactSet = new HashSet<string>(dt);
                    var docPhon = new Dictionary<string, int>();
                    foreach (string tok in dt)
                    {
                        if (tok.Length >= 4)
                        {
                            string c = TextUtil.MetaphoneLite(tok);
                            if (c.Length >= 2)
                            {
                                int cnt; docPhon.TryGetValue(c, out cnt); docPhon[c] = cnt + 1;
                            }
                        }
                    }
                    foreach (var qp in qPhon)
                    {
                        int hits;
                        if (docPhon.TryGetValue(qp.Value, out hits) && hits > 0)
                        {
                            double mult = exactSet.Contains(qp.Key) ? 0.5 : 1.25;
                            phonScore += mult * (1.0 + Math.Log(hits));
                        }
                    }
                    phonScore = Math.Min(2.5, phonScore / Math.Sqrt(qPhon.Count));
                }

                double coverage = qTerms.Count > 0 ? (double)matched / qTerms.Count : 1.0;
                double baseline = (bm25f * 1.0 + rrf * 1.2) * (0.7 + 0.6 * coverage);
                baselineScores[id] = baseline;

                double trecBonus = trec7Mode ? (hmm * 0.9 + ngramScore * 1.4) : (hmm * 0.35 + ngramScore * 0.45);
                double phonBonus = phoneticMode ? (phonScore * 0.65) : 0.0;
                double finalScore = baseline + trecBonus + phonBonus + rocchio[i];

                var item = new RankedResult();
                item.Id = id;
                item.Title = r.Title;
                item.Url = r.Url;
                item.Domain = TextUtil.ExtractHost(r.Url);
                item.Extension = FileCatalogUtil.InferExtension(r.Url, "a");
                item.Content = r.Content;
                item.Engines = new List<string>(r.Engines);
                item.Score.Bm25f = bm25f;
                item.Score.Rrf = rrf;
                item.Score.HmmLm = hmm;
                item.Score.CharNgram = ngramScore;
                item.Score.Phonetic = phonScore;
                item.Score.RocchioDelta = rocchio[i];
                item.Score.FinalScore = finalScore;
                item.Score.MatchedTerms = matched;
                item.Score.TotalTerms = qTerms.Count;
                ranked.Add(item);
            }

            // Sort final & baseline
            ranked.Sort(delegate(RankedResult a, RankedResult b) { return b.Score.FinalScore.CompareTo(a.Score.FinalScore); });

            var baselineOrder = new List<string>(baselineScores.Keys);
            baselineOrder.Sort(delegate(string a, string b) { return baselineScores[b].CompareTo(baselineScores[a]); });
            var baseIdxMap = new Dictionary<string, int>();
            for (int i = 0; i < baselineOrder.Count; i++) baseIdxMap[baselineOrder[i]] = i;

            // CLARIT Adaptive Logistic Calibration + Kendall Tau
            double mean = ranked.Average(x => x.Score.FinalScore);
            double variance = ranked.Average(x => Math.Pow(x.Score.FinalScore - mean, 2.0));
            double std = Math.Max(0.25, Math.Sqrt(variance));
            calibratedThreshold = mean + 0.15 * std;

            var mappedBase = new List<int>(ranked.Count);
            for (int i = 0; i < ranked.Count; i++)
            {
                RankedResult rr = ranked[i];
                double z = (rr.Score.FinalScore - calibratedThreshold) / std;
                double prob = 1.0 / (1.0 + Math.Exp(-1.35 * z));
                rr.Score.CalibratedProb = prob;
                rr.Score.Tier = prob >= 0.62 ? "High Match" : (prob >= 0.40 ? "Relevant" : "Borderline");

                int bIdx;
                if (!baseIdxMap.TryGetValue(rr.Id, out bIdx)) bIdx = i;
                int delta = bIdx - i;
                rr.Score.RankDelta = delta;
                if (delta > 0) diffSummary.MovedUp++;
                else if (delta < 0) diffSummary.MovedDown++;
                mappedBase.Add(bIdx);
            }

            if (mappedBase.Count >= 2)
            {
                int concordant = 0, discordant = 0;
                for (int i = 0; i < mappedBase.Count; i++)
                {
                    for (int j = i + 1; j < mappedBase.Count; j++)
                    {
                        if (mappedBase[i] < mappedBase[j]) concordant++;
                        else if (mappedBase[i] > mappedBase[j]) discordant++;
                    }
                }
                double pairs = mappedBase.Count * (mappedBase.Count - 1) / 2.0;
                diffSummary.KendallTau = pairs > 0 ? (concordant - discordant) / pairs : 1.0;
            }

            return ranked;
        }

        private static double[] ComputeRocchio(
            List<RawResult> raw,
            List<List<string>> docTokens,
            Dictionary<string, int> df,
            HashSet<string> posIds,
            HashSet<string> negIds)
        {
            int n = raw.Count;
            double[] res = new double[n];
            if ((posIds == null || posIds.Count == 0) && (negIds == null || negIds.Count == 0)) return res;

            var vecs = new List<Dictionary<string, double>>(n);
            for (int i = 0; i < n; i++)
            {
                var tf = CountMap(docTokens[i]);
                var v = new Dictionary<string, double>();
                double normSq = 0.0;
                foreach (var kv in tf)
                {
                    if (kv.Key.Length < 3 || TextUtil.Stopwords.Contains(kv.Key)) continue;
                    int d = 1; df.TryGetValue(kv.Key, out d);
                    double w = (1.0 + Math.Log(kv.Value)) * Math.Log(1.0 + (double)n / (d + 0.5));
                    v[kv.Key] = w;
                    normSq += w * w;
                }
                double norm = Math.Max(1e-9, Math.Sqrt(normSq));
                var unit = new Dictionary<string, double>();
                foreach (var kv in v) unit[kv.Key] = kv.Value / norm;
                vecs.Add(unit);
            }

            var posC = new Dictionary<string, double>();
            var negC = new Dictionary<string, double>();
            int pc = 0, nc = 0;
            for (int i = 0; i < n; i++)
            {
                string id = TextUtil.CanonicalUrl(raw[i].Url);
                if (posIds != null && posIds.Contains(id))
                {
                    pc++;
                    foreach (var kv in vecs[i]) { double cur; posC.TryGetValue(kv.Key, out cur); posC[kv.Key] = cur + kv.Value; }
                }
                else if (negIds != null && negIds.Contains(id))
                {
                    nc++;
                    foreach (var kv in vecs[i]) { double cur; negC.TryGetValue(kv.Key, out cur); negC[kv.Key] = cur + kv.Value; }
                }
            }
            if (pc > 0) foreach (string k in new List<string>(posC.Keys)) posC[k] /= pc;
            if (nc > 0) foreach (string k in new List<string>(negC.Keys)) negC[k] /= nc;

            for (int i = 0; i < n; i++)
            {
                string id = TextUtil.CanonicalUrl(raw[i].Url);
                double ps = pc > 0 ? Dot(vecs[i], posC) : 0.0;
                double ns = nc > 0 ? Dot(vecs[i], negC) : 0.0;
                double delta = (0.85 * ps - 0.55 * ns) * 3.2;
                if (posIds != null && posIds.Contains(id)) delta += 1.8;
                if (negIds != null && negIds.Contains(id)) delta -= 2.4;
                res[i] = Math.Max(-3.5, Math.Min(4.0, delta));
            }
            return res;
        }

        private static double Dot(Dictionary<string, double> a, Dictionary<string, double> b)
        {
            double s = 0.0;
            foreach (var kv in a)
            {
                double bv;
                if (b.TryGetValue(kv.Key, out bv)) s += kv.Value * bv;
            }
            return s;
        }

        private static Dictionary<string, int> CountMap(List<string> toks)
        {
            var m = new Dictionary<string, int>();
            for (int i = 0; i < toks.Count; i++)
            {
                int cur; m.TryGetValue(toks[i], out cur); m[toks[i]] = cur + 1;
            }
            return m;
        }

        private static HashSet<string> ExtractNgrams(string s, int n)
        {
            var set = new HashSet<string>();
            if (string.IsNullOrEmpty(s)) return set;
            string clean = Regex.Replace(s, "\\s+", " ").Trim();
            for (int i = 0; i <= clean.Length - n; i++)
            {
                set.Add(clean.Substring(i, n));
            }
            return set;
        }

        public static string BuildExtractionReport(string query, List<RankedResult> results, double threshold)
        {
            var sb = new StringBuilder();
            sb.AppendLine("# CleanSearch Algorithmic & TREC-7 Extraction Brief");
            sb.AppendLine("Query: " + query + " | Results: " + results.Count + " | CLARIT tau*: " + threshold.ToString("F2", CultureInfo.InvariantCulture));
            sb.AppendLine();

            // Keyphrases & KL-Divergence expansion terms
            var freq = new Dictionary<string, int>();
            var qSet = new HashSet<string>(TextUtil.Tokenize(query));
            foreach (var r in results)
            {
                foreach (string t in TextUtil.Tokenize(r.Title + " " + r.Content))
                {
                    if (t.Length < 4 || TextUtil.Stopwords.Contains(t) || qSet.Contains(t)) continue;
                    int cur; freq.TryGetValue(t, out cur); freq[t] = cur + 1;
                }
            }
            var topTerms = freq.OrderByDescending(k => k.Value).Take(10).Select(k => k.Key + " (" + k.Value + ")").ToArray();
            sb.AppendLine("## KL-Divergence / Corpus Expansion Terms");
            sb.AppendLine(topTerms.Length > 0 ? string.Join(", ", topTerms) : "(None)");
            sb.AppendLine();

            // LexRank-style top query-focused sentences
            sb.AppendLine("## Extractive Summary");
            int sentCount = 0;
            foreach (var r in results.Take(5))
            {
                string[] parts = Regex.Split(r.Content, "(?<=[.!?])\\s+");
                if (parts.Length > 0 && parts[0].Length > 25)
                {
                    sentCount++;
                    sb.AppendLine(sentCount + ". " + parts[0].Trim() + " [" + r.Domain + "]");
                }
            }
            sb.AppendLine();

            // DoD Semantic Forest (co-occurring concepts)
            sb.AppendLine("## Semantic Forest Concepts");
            var topRoots = freq.OrderByDescending(k => k.Value).Take(4).Select(k => k.Key).ToList();
            foreach (string root in topRoots)
            {
                var co = new Dictionary<string, int>();
                int docHits = 0;
                foreach (var r in results)
                {
                    var toks = new HashSet<string>(TextUtil.Tokenize(r.Title + " " + r.Content));
                    if (toks.Contains(root))
                    {
                        docHits++;
                        foreach (string t in toks)
                        {
                            if (t != root && t.Length >= 4 && !TextUtil.Stopwords.Contains(t))
                            {
                                int cur; co.TryGetValue(t, out cur); co[t] = cur + 1;
                            }
                        }
                    }
                }
                var children = co.OrderByDescending(k => k.Value).Take(4).Select(k => k.Key).ToArray();
                sb.AppendLine("  * " + root + " -> " + string.Join(", ", children) + " (" + docHits + " docs)");
            }
            sb.AppendLine();

            sb.AppendLine("## Top Ranked Citations");
            for (int i = 0; i < Math.Min(10, results.Count); i++)
            {
                var r = results[i];
                sb.AppendLine(string.Format(CultureInfo.InvariantCulture,
                    "{0}. [{1}]({2}) — Score {3:F2} | P(rel) {4:F0}%",
                    i + 1, r.Title, r.Url, r.Score.FinalScore, r.Score.CalibratedProb * 100.0));
            }
            return sb.ToString();
        }
    }

    public class CleanSearchForm : Form
    {
        private TextBox queryBox;
        private TextBox endpointBox;
        private TextBox proxyBox;
        private Button themeToggleBtn;
        private Panel topPanelRef;
        private Panel statusPanelRef;
        private CheckBox trec7Check;
        private CheckBox phoneticCheck;
        private CheckBox highMatchCheck;
        private CheckBox infiniteDepthCheck;
        private ComboBox resultSortBox;
        private ComboBox noiseShieldBox;
        private Button crawlButton;
        private ListBox resultList;
        private TextBox detailBox;
        private TextBox labBox;
        private ListBox libraryList;
        private TextBox assetFilterBox;
        private ComboBox assetCategoryBox;
        private ComboBox assetSortBox;
        private ListBox assetListBox;
        private Button downloadSelectedBtn;
        private Button downloadAllBtn;
        private Button downloadZipBtn;
        private TabControl inspectorTabs;
        private TabPage tabPreview;
        private Label previewMetaLabel;
        private PictureBox previewPictureBox;
        private RichTextBox previewTextBox;
        private TextBox previewFindBox;
        private Button previewPrevBtn;
        private Button previewNextBtn;
        private Button previewBackdropBtn;
        private Button previewZoomBtn;
        private TabPage tabTts;
        private ComboBox ttsVoiceBox;
        private ComboBox ttsRateBox;
        private TextBox ttsTitleBox;
        private TextBox ttsTranscriptBox;
        private Label ttsStatusLabel;
        private Button ttsExportWavBtn;
        private SpeechSynthesizer ttsSynth;
        private List<string> ttsVoiceIds = new List<string>();
        private Label statusLabel;

        private List<RawResult> rawResults = new List<RawResult>();
        private List<RankedResult> rankedResults = new List<RankedResult>();
        private List<AssetItem> discoveredAssets = new List<AssetItem>();
        private List<AssetItem> filteredAssets = new List<AssetItem>();
        private List<AssetItem> previewContextList = new List<AssetItem>();
        private int previewContextIndex = -1;
        private int previewBackdropMode = 0; // 0=Auto, 1=Dark, 2=White
        private bool previewZoomActual = false;
        private int previewFindOffset = 0;
        private string activeQuery = "bm25f hybrid search ranking architectures";
        private string activeDirectUrl = null;
        private double activeThreshold = 0.5;
        private long lastLatencyMs = 0;
        private CancellationTokenSource crawlCts = null;
        private bool isCrawling = false;
        private bool isDownloadingAssets = false;
        private bool isDarkMode = false;
        private string savedEndpoint = "https://searx.be";
        private string savedProxySpec = "";

        private HashSet<string> posFeedback = new HashSet<string>();
        private HashSet<string> negFeedback = new HashSet<string>();
        private List<BookmarkItem> bookmarks = new List<BookmarkItem>();
        private List<TopicMonitor> monitors = new List<TopicMonitor>();
        private string storagePath;
        private string settingsPath;

        public CleanSearchForm()
        {
            ServicePointManager.SecurityProtocol = (SecurityProtocolType)3072 | SecurityProtocolType.Tls;

            string appData = Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData);
            string dir = Path.Combine(appData, "CleanSearch");
            Directory.CreateDirectory(dir);
            storagePath = Path.Combine(dir, "library.json");
            settingsPath = Path.Combine(dir, "settings.json");
            LoadLibrary();
            LoadSettings();

            this.Text = "CleanSearch Windows — TREC-7 Hybrid Search & Extraction";
            this.Size = new Size(1220, 780);
            this.MinimumSize = new Size(960, 620);
            this.StartPosition = FormStartPosition.CenterScreen;
            this.Font = new Font("Segoe UI", 9.5f);
            this.FormClosing += delegate { SaveSettings(); };

            BuildUi();
            ApplyTheme();
            RunDemo();
        }

        private void BuildUi()
        {
            // Top Panel
            var topPanel = new Panel { Dock = DockStyle.Top, Height = 114, Padding = new Padding(10, 8, 10, 4), BackColor = Color.FromArgb(245, 247, 250) };
            topPanelRef = topPanel;

            var lblQ = new Label { Text = "Query / URL:", Left = 10, Top = 12, Width = 86 };
            queryBox = new TextBox { Left = 98, Top = 9, Width = 640, Anchor = AnchorStyles.Top | AnchorStyles.Left | AnchorStyles.Right, Text = activeQuery };
            queryBox.KeyDown += delegate(object s, KeyEventArgs e)
            {
                if (e.KeyCode == Keys.Enter) { e.SuppressKeyPress = true; ExecuteSearch(); }
            };

            var searchBtn = new Button { Text = "Search / Fetch", Left = 746, Top = 8, Width = 112, Height = 27, Anchor = AnchorStyles.Top | AnchorStyles.Right };
            searchBtn.Click += delegate { ExecuteSearch(); };

            var demoBtn = new Button { Text = "Demo", Left = 864, Top = 8, Width = 72, Height = 27, Anchor = AnchorStyles.Top | AnchorStyles.Right };
            demoBtn.Click += delegate { RunDemo(); };

            crawlButton = new Button { Text = "Crawl Inf", Left = 942, Top = 8, Width = 92, Height = 27, Enabled = false, Anchor = AnchorStyles.Top | AnchorStyles.Right };
            crawlButton.Click += delegate { CrawlSite(); };

            var saveMonBtn = new Button { Text = "Save Monitor", Left = 1040, Top = 8, Width = 110, Height = 27, Anchor = AnchorStyles.Top | AnchorStyles.Right };
            saveMonBtn.Click += delegate { SaveMonitor(); };

            trec7Check = new CheckBox { Text = "TREC-7 Suite", Left = 10, Top = 46, Width = 108, Checked = true };
            trec7Check.CheckedChanged += delegate { RerankAndRender(); };

            phoneticCheck = new CheckBox { Text = "Phonetic SDR/OCR", Left = 122, Top = 46, Width = 142, Checked = true };
            phoneticCheck.CheckedChanged += delegate { RerankAndRender(); };

            highMatchCheck = new CheckBox { Text = "CLARIT High Match", Left = 268, Top = 46, Width = 142, Checked = false };
            highMatchCheck.CheckedChanged += delegate { RerankAndRender(); };

            infiniteDepthCheck = new CheckBox { Text = "Infinite Depth", Left = 414, Top = 46, Width = 112, Checked = true };
            infiniteDepthCheck.CheckedChanged += delegate
            {
                if (!isCrawling) crawlButton.Text = infiniteDepthCheck.Checked ? "Crawl Inf" : "Crawl Site";
            };

            var lblSort = new Label { Text = "Sort:", Left = 526, Top = 49, Width = 36 };
            resultSortBox = new ComboBox { Left = 564, Top = 45, Width = 128, DropDownStyle = ComboBoxStyle.DropDownList };
            resultSortBox.Items.AddRange(new object[] { "Hybrid Score", "Filetype A-Z", "Domain A-Z" });
            resultSortBox.SelectedIndex = 0;
            resultSortBox.SelectedIndexChanged += delegate { RerankAndRender(); };

            var lblEp = new Label { Text = "Endpoint:", Left = 702, Top = 49, Width = 62 };
            endpointBox = new TextBox { Left = 766, Top = 46, Width = 240, Text = savedEndpoint };
            endpointBox.TextChanged += delegate { savedEndpoint = endpointBox.Text.Trim(); };

            themeToggleBtn = new Button { Text = isDarkMode ? "Light" : "Dark", Left = 1014, Top = 45, Width = 66, Height = 26, Anchor = AnchorStyles.Top | AnchorStyles.Right };
            themeToggleBtn.Click += delegate { isDarkMode = !isDarkMode; ApplyTheme(); SaveSettings(); };

            var lblShield = new Label { Text = "Shield:", Left = 10, Top = 82, Width = 48 };
            noiseShieldBox = new ComboBox { Left = 60, Top = 78, Width = 106, DropDownStyle = ComboBoxStyle.DropDownList };
            noiseShieldBox.Items.AddRange(new object[] { "Off (Flag)", "No Ads", "Strict" });
            noiseShieldBox.SelectedIndex = 1;
            noiseShieldBox.SelectedIndexChanged += delegate { RerankAndRender(); };

            var lblOps = new Label { Text = "Ops:", Left = 178, Top = 82, Width = 34 };
            var opNoAds = new Button { Text = "No Ads", Left = 216, Top = 78, Width = 68, Height = 25 };
            opNoAds.Click += delegate { AppendOperator("-inurl:sponsored -inurl:affiliate -coupon -promo"); };
            var opNoSeo = new Button { Text = "Kill SEO", Left = 290, Top = 78, Width = 72, Height = 25 };
            opNoSeo.Click += delegate { AppendOperator("-site:pinterest.com -site:quora.com source:primary"); };
            var opAcad = new Button { Text = "Academic", Left = 368, Top = 78, Width = 78, Height = 25 };
            opAcad.Click += delegate { AppendOperator("net:academic"); };
            var opOnion = new Button { Text = ".onion v3", Left = 452, Top = 78, Width = 78, Height = 25 };
            opOnion.Click += delegate { AppendOperator("net:onion onion:v3"); };
            var opClearnet = new Button { Text = "Clearnet", Left = 536, Top = 78, Width = 74, Height = 25 };
            opClearnet.Click += delegate { AppendOperator("net:clearnet"); };
            var opPdf = new Button { Text = "PDFs", Left = 616, Top = 78, Width = 58, Height = 25 };
            opPdf.Click += delegate { AppendOperator("filetype:pdf"); };
            var epMarg = new Button { Text = "Use Marginalia", Left = 684, Top = 78, Width = 108, Height = 25 };
            epMarg.Click += delegate { endpointBox.Text = "https://search.marginalia.nu/search?query={query}"; };
            var epMojeek = new Button { Text = "Use Mojeek", Left = 798, Top = 78, Width = 92, Height = 25 };
            epMojeek.Click += delegate { endpointBox.Text = "https://www.mojeek.com/search?q={query}"; };
            var lblProxy = new Label { Text = "Proxy:", Left = 900, Top = 82, Width = 44 };
            proxyBox = new TextBox { Left = 946, Top = 79, Width = 148, Text = savedProxySpec };
            proxyBox.TextChanged += delegate { savedProxySpec = proxyBox.Text.Trim(); };

            topPanel.Controls.AddRange(new Control[] { lblQ, queryBox, searchBtn, demoBtn, crawlButton, saveMonBtn, trec7Check, phoneticCheck, highMatchCheck, infiniteDepthCheck, lblSort, resultSortBox, lblEp, endpointBox, themeToggleBtn, lblShield, noiseShieldBox, lblOps, opNoAds, opNoSeo, opAcad, opOnion, opClearnet, opPdf, epMarg, epMojeek, lblProxy, proxyBox });

            // Status Bar
            var statusPanel = new Panel { Dock = DockStyle.Bottom, Height = 28, BackColor = Color.FromArgb(236, 240, 246), Padding = new Padding(10, 5, 10, 4) };
            statusPanelRef = statusPanel;
            statusLabel = new Label { Dock = DockStyle.Fill, Font = new Font("Consolas", 9f), Text = "Ready." };
            statusPanel.Controls.Add(statusLabel);

            // Split Container
            var split = new SplitContainer { Dock = DockStyle.Fill, SplitterDistance = 640 };

            // Left: Result list + Rocchio feedback action strip
            var leftActions = new FlowLayoutPanel { Dock = DockStyle.Bottom, Height = 40, Padding = new Padding(6, 5, 6, 4) };
            var openBtn = new Button { Text = "Open URL", Width = 86, Height = 28 };
            openBtn.Click += delegate { OpenSelected(); };
            var previewResBtn = new Button { Text = "Preview File", Width = 92, Height = 28 };
            previewResBtn.Click += delegate { PreviewSelectedResult(); };
            var relBtn = new Button { Text = "Relevant (+)", Width = 96, Height = 28 };
            relBtn.Click += delegate { ToggleFeedback(true); };
            var irrelBtn = new Button { Text = "Irrelevant (-)", Width = 96, Height = 28 };
            irrelBtn.Click += delegate { ToggleFeedback(false); };
            var clearFbBtn = new Button { Text = "Clear FB", Width = 76, Height = 28 };
            clearFbBtn.Click += delegate { posFeedback.Clear(); negFeedback.Clear(); RerankAndRender(); };
            var bmBtn = new Button { Text = "Bookmark", Width = 86, Height = 28 };
            bmBtn.Click += delegate { BookmarkSelected(); };
            leftActions.Controls.AddRange(new Control[] { openBtn, previewResBtn, relBtn, irrelBtn, clearFbBtn, bmBtn });

            resultList = new ListBox { Dock = DockStyle.Fill, DrawMode = DrawMode.OwnerDrawFixed, ItemHeight = 48, IntegralHeight = false };
            resultList.DrawItem += DrawResultItem;
            resultList.SelectedIndexChanged += delegate { RenderDetail(); };
            resultList.DoubleClick += delegate { OpenSelected(); };

            split.Panel1.Controls.Add(resultList);
            split.Panel1.Controls.Add(leftActions);

            // Right: Inspector Tabs
            var tabs = new TabControl { Dock = DockStyle.Fill };
            inspectorTabs = tabs;

            var tabDetail = new TabPage("Score Breakdown");
            detailBox = new TextBox { Dock = DockStyle.Fill, Multiline = true, ReadOnly = true, ScrollBars = ScrollBars.Vertical, Font = new Font("Consolas", 9.5f), BackColor = Color.White };
            tabDetail.Controls.Add(detailBox);

            var tabLab = new TabPage("TREC-7 Lab & Brief");
            labBox = new TextBox { Dock = DockStyle.Fill, Multiline = true, ReadOnly = true, ScrollBars = ScrollBars.Vertical, Font = new Font("Consolas", 9.5f), BackColor = Color.White };
            var labBtnBar = new FlowLayoutPanel { Dock = DockStyle.Bottom, Height = 36, Padding = new Padding(4, 3, 4, 3) };
            var copyBriefBtn = new Button { Text = "Copy Markdown Brief", Width = 160, Height = 28 };
            copyBriefBtn.Click += delegate
            {
                if (!string.IsNullOrEmpty(labBox.Text))
                {
                    Clipboard.SetText(labBox.Text);
                    statusLabel.Text = "Copied Markdown Brief to clipboard.";
                }
            };
            var exportHtmlBtn = new Button { Text = "Export HTML Dossier", Width = 160, Height = 28 };
            exportHtmlBtn.Click += delegate { ExportHtmlDossier(); };
            labBtnBar.Controls.AddRange(new Control[] { copyBriefBtn, exportHtmlBtn });
            tabLab.Controls.Add(labBox);
            tabLab.Controls.Add(labBtnBar);

            var tabLib = new TabPage("Monitors & Bookmarks");
            libraryList = new ListBox { Dock = DockStyle.Fill, Font = new Font("Segoe UI", 9.5f) };
            var libBar = new FlowLayoutPanel { Dock = DockStyle.Bottom, Height = 38, Padding = new Padding(4) };
            var runLibBtn = new Button { Text = "Run Monitor / Open Bookmark", Width = 190, Height = 28 };
            runLibBtn.Click += delegate { ActivateLibraryItem(); };
            var delLibBtn = new Button { Text = "Delete", Width = 80, Height = 28 };
            delLibBtn.Click += delegate { DeleteLibraryItem(); };
            libBar.Controls.AddRange(new Control[] { runLibBtn, delLibBtn });
            tabLib.Controls.Add(libraryList);
            tabLib.Controls.Add(libBar);

            var tabAssets = new TabPage("Links & Files");
            var assetTopBar = new Panel { Dock = DockStyle.Top, Height = 36, Padding = new Padding(4) };
            assetFilterBox = new TextBox { Left = 4, Top = 6, Width = 180 };
            assetFilterBox.TextChanged += delegate { RefreshAssetsUi(); };
            assetCategoryBox = new ComboBox { Left = 190, Top = 6, Width = 104, DropDownStyle = ComboBoxStyle.DropDownList };
            assetCategoryBox.Items.AddRange(new object[] { "All", "HTML", "JS/TS", "CSS", "Data", "Docs", "Media", "Archives", "Other" });
            assetCategoryBox.SelectedIndex = 0;
            assetCategoryBox.SelectedIndexChanged += delegate { RefreshAssetsUi(); };
            assetSortBox = new ComboBox { Left = 300, Top = 6, Width = 120, DropDownStyle = ComboBoxStyle.DropDownList };
            assetSortBox.Items.AddRange(new object[] { "Order", "Category", "Ext A-Z", "Name A-Z", "Domain A-Z", "HTML Tag" });
            assetSortBox.SelectedIndex = 1;
            assetSortBox.SelectedIndexChanged += delegate { RefreshAssetsUi(); };
            assetTopBar.Controls.AddRange(new Control[] { assetFilterBox, assetCategoryBox, assetSortBox });

            assetListBox = new ListBox { Dock = DockStyle.Fill, Font = new Font("Consolas", 8.75f), IntegralHeight = false };
            assetListBox.DoubleClick += delegate { PreviewSelectedAsset(); };

            var assetBar = new FlowLayoutPanel { Dock = DockStyle.Bottom, Height = 42, Padding = new Padding(4) };
            var previewAssetBtn = new Button { Text = "Preview", Width = 78, Height = 28 };
            previewAssetBtn.Click += delegate { PreviewSelectedAsset(); };
            downloadSelectedBtn = new Button { Text = "Download", Width = 88, Height = 28 };
            downloadSelectedBtn.Click += delegate { DownloadSelectedAsset(); };
            downloadAllBtn = new Button { Text = "Download All", Width = 92, Height = 28 };
            downloadAllBtn.Click += delegate { DownloadFilteredAssets(); };
            downloadZipBtn = new Button { Text = "Zip Export", Width = 84, Height = 28 };
            downloadZipBtn.Click += delegate { DownloadFilteredAssetsAsZip(); };
            var copyUrlsBtn = new Button { Text = "Copy URLs", Width = 78, Height = 28 };
            copyUrlsBtn.Click += delegate { CopyFilteredAssetUrls(); };
            var exportCsvBtn = new Button { Text = "Export CSV", Width = 82, Height = 28 };
            exportCsvBtn.Click += delegate { ExportAssetsCsv(); };
            assetBar.Controls.AddRange(new Control[] { previewAssetBtn, downloadSelectedBtn, downloadAllBtn, downloadZipBtn, copyUrlsBtn, exportCsvBtn });
            tabAssets.Controls.Add(assetListBox);
            tabAssets.Controls.Add(assetTopBar);
            tabAssets.Controls.Add(assetBar);

            tabPreview = new TabPage("File Preview");
            var previewTop = new Panel { Dock = DockStyle.Top, Height = 58, Padding = new Padding(6, 4, 6, 4) };
            previewMetaLabel = new Label { Left = 6, Top = 4, Width = 500, Height = 20, Font = new Font("Consolas", 8.5f), Text = "Select any file or image to preview.", Anchor = AnchorStyles.Top | AnchorStyles.Left | AnchorStyles.Right };
            previewPrevBtn = new Button { Text = "< Prev", Left = 6, Top = 26, Width = 64, Height = 26, Enabled = false };
            previewPrevBtn.Click += delegate { StepPreview(-1); };
            previewNextBtn = new Button { Text = "Next >", Left = 74, Top = 26, Width = 64, Height = 26, Enabled = false };
            previewNextBtn.Click += delegate { StepPreview(1); };
            previewBackdropBtn = new Button { Text = "Backdrop: Auto", Left = 144, Top = 26, Width = 104, Height = 26 };
            previewBackdropBtn.Click += delegate { CyclePreviewBackdrop(); };
            previewZoomBtn = new Button { Text = "Zoom: Fit", Left = 252, Top = 26, Width = 82, Height = 26 };
            previewZoomBtn.Click += delegate { TogglePreviewZoom(); };
            previewFindBox = new TextBox { Left = 340, Top = 28, Width = 112 };
            var previewFindBtn = new Button { Text = "Find", Left = 456, Top = 26, Width = 52, Height = 26 };
            previewFindBtn.Click += delegate { FindNextInPreview(); };
            previewTop.Controls.AddRange(new Control[] { previewMetaLabel, previewPrevBtn, previewNextBtn, previewBackdropBtn, previewZoomBtn, previewFindBox, previewFindBtn });

            previewPictureBox = new PictureBox { Dock = DockStyle.Fill, SizeMode = PictureBoxSizeMode.Zoom, BackColor = Color.FromArgb(236, 240, 246), Visible = false };
            previewTextBox = new RichTextBox { Dock = DockStyle.Fill, ReadOnly = true, ScrollBars = RichTextBoxScrollBars.Both, WordWrap = false, Font = new Font("Consolas", 9f), BackColor = Color.White, BorderStyle = BorderStyle.None, Text = "Pick any image, HTML, JS, CSS, JSON, CSV, XML, PDF, or archive from Links & Files or Results and click Preview." };

            var previewBottom = new FlowLayoutPanel { Dock = DockStyle.Bottom, Height = 38, Padding = new Padding(4) };
            var savePreviewBtn = new Button { Text = "Save File", Width = 88, Height = 28 };
            savePreviewBtn.Click += delegate
            {
                if (previewContextIndex >= 0 && previewContextIndex < previewContextList.Count)
                    DownloadBatchAsync(new List<AssetItem> { previewContextList[previewContextIndex] });
            };
            var copyPreviewBtn = new Button { Text = "Copy Text", Width = 88, Height = 28 };
            copyPreviewBtn.Click += delegate
            {
                if (!string.IsNullOrEmpty(previewTextBox.Text))
                {
                    Clipboard.SetText(previewTextBox.Text);
                    statusLabel.Text = "Copied preview text to clipboard.";
                }
            };
            var openPreviewBtn = new Button { Text = "Open in Browser", Width = 118, Height = 28 };
            openPreviewBtn.Click += delegate
            {
                if (previewContextIndex >= 0 && previewContextIndex < previewContextList.Count)
                {
                    string safe = TextUtil.SafeUrl(previewContextList[previewContextIndex].Url);
                    if (safe != null) { try { Process.Start(safe); } catch { } }
                }
            };
            var listenPreviewBtn = new Button { Text = "Listen (AU)", Width = 92, Height = 28 };
            listenPreviewBtn.Click += delegate { LoadPreviewIntoTts(); };
            previewBottom.Controls.AddRange(new Control[] { savePreviewBtn, listenPreviewBtn, copyPreviewBtn, openPreviewBtn });

            tabPreview.Controls.Add(previewTextBox);
            tabPreview.Controls.Add(previewPictureBox);
            tabPreview.Controls.Add(previewTop);
            tabPreview.Controls.Add(previewBottom);

            tabTts = new TabPage("TTS Reader");
            var ttsTop = new Panel { Dock = DockStyle.Top, Height = 104, Padding = new Padding(6, 4, 6, 4) };
            var lblVoice = new Label { Text = "Voice:", Left = 6, Top = 8, Width = 44, Height = 20 };
            ttsVoiceBox = new ComboBox { Left = 52, Top = 5, Width = 280, DropDownStyle = ComboBoxStyle.DropDownList };
            var lblRate = new Label { Text = "Speed:", Left = 340, Top = 8, Width = 48, Height = 20 };
            ttsRateBox = new ComboBox { Left = 390, Top = 5, Width = 96, DropDownStyle = ComboBoxStyle.DropDownList };
            ttsRateBox.Items.AddRange(new object[] { "0.6x (-4)", "0.8x (-2)", "1.0x (0)", "1.2x (+2)", "1.5x (+4)", "1.8x (+6)" });
            ttsRateBox.SelectedIndex = 2;

            var btnLoadResult = new Button { Text = "Load Selected Result", Left = 6, Top = 36, Width = 136, Height = 26 };
            btnLoadResult.Click += delegate { LoadSelectedResultIntoTts(); };
            var btnLoadPrev = new Button { Text = "Load Preview", Left = 148, Top = 36, Width = 100, Height = 26 };
            btnLoadPrev.Click += delegate { LoadPreviewIntoTts(); };
            ttsTitleBox = new TextBox { Left = 256, Top = 38, Width = 230, Text = "CleanSearch Document" };

            var btnSpeak = new Button { Text = "Speak", Left = 6, Top = 68, Width = 68, Height = 26 };
            btnSpeak.Click += delegate { TtsSpeak(); };
            var btnPause = new Button { Text = "Pause", Left = 78, Top = 68, Width = 62, Height = 26 };
            btnPause.Click += delegate { TtsPause(); };
            var btnResume = new Button { Text = "Resume", Left = 144, Top = 68, Width = 68, Height = 26 };
            btnResume.Click += delegate { TtsResume(); };
            var btnStopTts = new Button { Text = "Stop", Left = 216, Top = 68, Width = 58, Height = 26 };
            btnStopTts.Click += delegate { TtsStop(); };
            ttsExportWavBtn = new Button { Text = "Save .WAV Audio", Left = 282, Top = 68, Width = 126, Height = 26 };
            ttsExportWavBtn.Click += delegate { ExportTtsWavAsync(); };
            ttsTop.Controls.AddRange(new Control[] { lblVoice, ttsVoiceBox, lblRate, ttsRateBox, btnLoadResult, btnLoadPrev, ttsTitleBox, btnSpeak, btnPause, btnResume, btnStopTts, ttsExportWavBtn });

            ttsTranscriptBox = new TextBox { Dock = DockStyle.Fill, Multiline = true, ScrollBars = ScrollBars.Both, WordWrap = true, Font = new Font("Segoe UI", 9.5f), BackColor = Color.White, Text = "Select a PDF or HTML web result and click 'Load Selected Result', or paste any text here to listen aloud with Australian (en-AU) voice options and export a .WAV file." };
            ttsStatusLabel = new Label { Dock = DockStyle.Bottom, Height = 24, Padding = new Padding(6, 4, 6, 0), Font = new Font("Consolas", 8.5f), Text = "TTS ready." };

            tabTts.Controls.Add(ttsTranscriptBox);
            tabTts.Controls.Add(ttsTop);
            tabTts.Controls.Add(ttsStatusLabel);

            tabs.TabPages.Add(tabDetail);
            tabs.TabPages.Add(tabLab);
            tabs.TabPages.Add(tabAssets);
            tabs.TabPages.Add(tabPreview);
            tabs.TabPages.Add(tabTts);
            tabs.TabPages.Add(tabLib);
            split.Panel2.Controls.Add(tabs);

            this.Controls.Add(split);
            this.Controls.Add(topPanel);
            this.Controls.Add(statusPanel);
            this.FormClosing += delegate { DisposeTts(); };
            InitTtsEngine();
            RefreshLibraryUi();
        }

        private void DrawResultItem(object sender, DrawItemEventArgs e)
        {
            if (e.Index < 0 || e.Index >= rankedResults.Count) return;
            e.DrawBackground();
            RankedResult r = rankedResults[e.Index];
            bool selected = (e.State & DrawItemState.Selected) == DrawItemState.Selected;

            string delta = r.Score.RankDelta > 0 ? " [+" + r.Score.RankDelta + " UP]" :
                           (r.Score.RankDelta < 0 ? " [" + r.Score.RankDelta + " DN]" : "");
            string fb = posFeedback.Contains(r.Id) ? " [+REL]" : (negFeedback.Contains(r.Id) ? " [-IRR]" : "");
            string extBadge = string.IsNullOrEmpty(r.Extension) ? "" : ("[." + r.Extension.ToUpperInvariant() + "] ");
            string line1 = "#" + (e.Index + 1) + delta + fb + "  " + extBadge + r.Title;
            string line2 = string.Format(CultureInfo.InvariantCulture,
                "{0}  |  Score {1:F2}  |  CLARIT {2:F0}% ({3})",
                r.Domain, r.Score.FinalScore, r.Score.CalibratedProb * 100.0, r.Score.Tier);

            Color fg1 = selected ? SystemColors.HighlightText : (isDarkMode ? Color.FromArgb(235, 240, 248) : Color.FromArgb(20, 28, 45));
            Color fg2 = selected ? SystemColors.HighlightText : (isDarkMode ? Color.FromArgb(160, 174, 192) : Color.FromArgb(90, 102, 120));

            using (var b1 = new SolidBrush(fg1))
            using (var b2 = new SolidBrush(fg2))
            using (var f1 = new Font("Segoe UI", 9.5f, FontStyle.Bold))
            using (var f2 = new Font("Consolas", 8.5f))
            {
                e.Graphics.DrawString(line1, f1, b1, e.Bounds.Left + 8, e.Bounds.Top + 5);
                e.Graphics.DrawString(line2, f2, b2, e.Bounds.Left + 8, e.Bounds.Top + 26);
            }
            e.DrawFocusRectangle();
        }

        private void RunDemo()
        {
            StopCrawlIfRunning();
            activeDirectUrl = null;
            crawlButton.Enabled = false;
            posFeedback.Clear();
            negFeedback.Clear();
            activeQuery = "bm25f hybrid search ranking architectures";
            queryBox.Text = activeQuery;
            rawResults = CleanSearchEngine.DemoResults();
            discoveredAssets = FileCatalogUtil.FromRawResults(rawResults);
            lastLatencyMs = 2;
            RerankAndRender();
            RefreshAssetsUi();
        }

        private void ExecuteSearch()
        {
            string input = queryBox.Text.Trim();
            if (string.IsNullOrEmpty(input)) return;
            StopCrawlIfRunning();
            posFeedback.Clear();
            negFeedback.Clear();
            statusLabel.Text = "Fetching: " + input + " ...";

            string inPage;
            string direct = TextUtil.DetectDirectUrl(input, out inPage);
            string endpoint = endpointBox.Text.Trim();

            Task.Run(delegate
            {
                var sw = Stopwatch.StartNew();
                try
                {
                    if (direct != null)
                    {
                        string html = DownloadText(direct);
                        var parsed = TextUtil.ParseHtmlPage(direct, html);
                        var assets = FileCatalogUtil.ExtractAllWebAssets(html, direct, 500);
                        sw.Stop();
                        this.BeginInvoke((Action)delegate
                        {
                            activeDirectUrl = direct;
                            crawlButton.Enabled = true;
                            activeQuery = string.IsNullOrWhiteSpace(inPage) ? TextUtil.ExtractHost(direct) : inPage;
                            rawResults = parsed;
                            discoveredAssets = assets;
                            lastLatencyMs = Math.Max(1, sw.ElapsedMilliseconds);
                            RerankAndRender();
                            RefreshAssetsUi();
                        });
                    }
                    else
                    {
                        string url = endpoint.Contains("{query}")
                            ? endpoint.Replace("{query}", Uri.EscapeDataString(input))
                            : endpoint.TrimEnd('/') + "/search?q=" + Uri.EscapeDataString(input) + "&format=json";
                        string body = DownloadText(url);
                        var parsed = ParseSearxOrHtml(url, body);
                        var assets = body.TrimStart().StartsWith("{")
                            ? FileCatalogUtil.FromRawResults(parsed)
                            : FileCatalogUtil.ExtractAllWebAssets(body, url, 500);
                        sw.Stop();
                        this.BeginInvoke((Action)delegate
                        {
                            activeDirectUrl = null;
                            crawlButton.Enabled = false;
                            activeQuery = input;
                            rawResults = parsed;
                            discoveredAssets = assets;
                            lastLatencyMs = Math.Max(1, sw.ElapsedMilliseconds);
                            RerankAndRender();
                            RefreshAssetsUi();
                        });
                    }
                }
                catch (Exception ex)
                {
                    this.BeginInvoke((Action)delegate
                    {
                        statusLabel.Text = "Fetch error: " + ex.Message + " (Tip: enter any direct URL like wikipedia.org or click Demo)";
                    });
                }
            });
        }

        private void StopCrawlIfRunning()
        {
            if (crawlCts != null)
            {
                try { crawlCts.Cancel(); } catch { }
                crawlCts = null;
            }
            isCrawling = false;
            if (crawlButton != null)
            {
                crawlButton.Text = (infiniteDepthCheck != null && infiniteDepthCheck.Checked) ? "Crawl Inf" : "Crawl Site";
            }
        }

        private void CrawlSite()
        {
            if (isCrawling)
            {
                StopCrawlIfRunning();
                statusLabel.Text = "Crawl stopped (" + rawResults.Count + " indexed entries kept).";
                return;
            }
            if (string.IsNullOrEmpty(activeDirectUrl)) return;

            bool infiniteMode = infiniteDepthCheck.Checked;
            string seed = activeDirectUrl;
            string seedHost = TextUtil.ExtractHost(seed);
            isCrawling = true;
            crawlButton.Text = "Stop Crawl";
            crawlCts = new CancellationTokenSource();
            CancellationToken token = crawlCts.Token;

            var initialSnapshot = new List<RawResult>(rawResults);
            var initialAssets = new List<AssetItem>(discoveredAssets);
            statusLabel.Text = (infiniteMode ? "Infinite crawl started on " : "Crawling ") + seedHost + " (click Stop Crawl to halt)...";

            Task.Run(delegate
            {
                var sw = Stopwatch.StartNew();
                var mergedByCanon = new Dictionary<string, RawResult>(StringComparer.OrdinalIgnoreCase);
                var mergedOrder = new List<string>();
                var mergedAssets = new Dictionary<string, AssetItem>(StringComparer.OrdinalIgnoreCase);
                var assetOrderList = new List<AssetItem>();
                for (int ai = 0; ai < initialAssets.Count; ai++)
                {
                    string ac = TextUtil.CanonicalUrl(initialAssets[ai].Url);
                    if (!mergedAssets.ContainsKey(ac))
                    {
                        mergedAssets[ac] = initialAssets[ai];
                        assetOrderList.Add(initialAssets[ai]);
                    }
                }
                for (int i = 0; i < initialSnapshot.Count; i++)
                {
                    string c = TextUtil.CanonicalUrl(initialSnapshot[i].Url);
                    if (!mergedByCanon.ContainsKey(c))
                    {
                        mergedByCanon[c] = initialSnapshot[i];
                        mergedOrder.Add(c);
                    }
                }

                var visited = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
                var queued = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
                var frontier = new Queue<KeyValuePair<string, int>>();

                string seedCanon = TextUtil.CanonicalUrl(seed);
                visited.Add(seedCanon);
                queued.Add(seedCanon);

                // Enqueue initial links from seed page at depth 1
                var seedLinks = initialSnapshot
                    .Where(r => r.Url != seed && !r.Url.Contains("#section-"))
                    .OrderByDescending(r => TextUtil.ExtractHost(r.Url) == seedHost ? 1 : 0)
                    .ToList();
                int initLimit = infiniteMode ? seedLinks.Count : 5;
                for (int i = 0; i < seedLinks.Count && frontier.Count < initLimit; i++)
                {
                    string u = TextUtil.SafeUrl(seedLinks[i].Url);
                    if (u == null) continue;
                    if (infiniteMode && TextUtil.ExtractHost(u) != seedHost) continue;
                    string c = TextUtil.CanonicalUrl(u);
                    if (queued.Add(c)) frontier.Enqueue(new KeyValuePair<string, int>(u, 1));
                }

                int pagesCrawled = 1;
                int maxDepth = 0;

                while (frontier.Count > 0 && !token.IsCancellationRequested)
                {
                    var next = frontier.Dequeue();
                    string targetUrl = next.Key;
                    int depth = next.Value;
                    string targetCanon = TextUtil.CanonicalUrl(targetUrl);
                    if (!visited.Add(targetCanon)) continue;

                    try
                    {
                        string html = DownloadText(targetUrl);
                        if (token.IsCancellationRequested) break;
                        var pageRes = TextUtil.ParseHtmlPage(targetUrl, html);
                        var pageAssets = FileCatalogUtil.ExtractAllWebAssets(html, targetUrl, 300);
                        for (int pa = 0; pa < pageAssets.Count; pa++)
                        {
                            string ac = TextUtil.CanonicalUrl(pageAssets[pa].Url);
                            if (!mergedAssets.ContainsKey(ac))
                            {
                                pageAssets[pa].DiscoveredOrder = assetOrderList.Count;
                                mergedAssets[ac] = pageAssets[pa];
                                assetOrderList.Add(pageAssets[pa]);
                            }
                        }
                        if (pageRes.Count > 0)
                        {
                            pagesCrawled++;
                            if (depth > maxDepth) maxDepth = depth;
                            RawResult primary = pageRes[0];
                            string tag = "crawl-d" + depth;
                            primary.Engines.Add(tag);
                            primary.EngineRanks[tag] = depth + 1;
                            if (!mergedByCanon.ContainsKey(targetCanon)) mergedOrder.Add(targetCanon);
                            mergedByCanon[targetCanon] = primary;

                            // Infinite depth: recursively enqueue all newly discovered same-host links at depth + 1
                            if (infiniteMode)
                            {
                                int addedFromPage = 0;
                                for (int j = 1; j < pageRes.Count && addedFromPage < 18; j++)
                                {
                                    string childUrl = TextUtil.SafeUrl(pageRes[j].Url);
                                    if (childUrl == null || childUrl.Contains("#section-")) continue;
                                    if (TextUtil.ExtractHost(childUrl) != seedHost) continue;
                                    string childCanon = TextUtil.CanonicalUrl(childUrl);
                                    if (!visited.Contains(childCanon) && queued.Add(childCanon))
                                    {
                                        frontier.Enqueue(new KeyValuePair<string, int>(childUrl, depth + 1));
                                        addedFromPage++;
                                    }
                                }
                            }

                            var snapshotList = new List<RawResult>(mergedOrder.Count);
                            for (int k = 0; k < mergedOrder.Count; k++) snapshotList.Add(mergedByCanon[mergedOrder[k]]);
                            var assetSnap = new List<AssetItem>(assetOrderList);
                            int pSnap = pagesCrawled;
                            int dSnap = maxDepth;
                            int qSnap = frontier.Count;
                            long msSnap = Math.Max(1, sw.ElapsedMilliseconds);

                            this.BeginInvoke((Action)delegate
                            {
                                if (!isCrawling) return;
                                rawResults = snapshotList;
                                discoveredAssets = assetSnap;
                                lastLatencyMs = msSnap;
                                RerankAndRender();
                                RefreshAssetsUi();
                                statusLabel.Text = string.Format(CultureInfo.InvariantCulture,
                                    "Crawling {0} | Depth {1} | {2} pages | {3} files/links | {4} queued",
                                    infiniteMode ? "INF" : "1-Hop", dSnap, pSnap, assetSnap.Count, qSnap);
                            });
                        }
                    }
                    catch { }
                }

                sw.Stop();
                var finalList = new List<RawResult>(mergedOrder.Count);
                for (int k = 0; k < mergedOrder.Count; k++) finalList.Add(mergedByCanon[mergedOrder[k]]);
                var finalAssets = new List<AssetItem>(assetOrderList);
                int finalPages = pagesCrawled;
                int finalDepth = maxDepth;
                long finalMs = Math.Max(1, sw.ElapsedMilliseconds);

                this.BeginInvoke((Action)delegate
                {
                    bool wasStopped = token.IsCancellationRequested;
                    isCrawling = false;
                    crawlCts = null;
                    crawlButton.Text = infiniteDepthCheck.Checked ? "Crawl Inf" : "Crawl Site";
                    rawResults = finalList;
                    discoveredAssets = finalAssets;
                    lastLatencyMs = finalMs;
                    RerankAndRender();
                    RefreshAssetsUi();
                    statusLabel.Text = string.Format(CultureInfo.InvariantCulture,
                        "{0}: Depth {1} | {2} pages | {3} files/links in {4}ms",
                        wasStopped ? "Crawl stopped" : "Crawl complete",
                        finalDepth, finalPages, finalAssets.Count, finalMs);
                });
            });
        }

        private WebClient CreateWebClient(string userAgent)
        {
            var wc = new WebClient();
            wc.Encoding = Encoding.UTF8;
            wc.Headers.Add("User-Agent", userAgent);
            string spec = savedProxySpec != null ? savedProxySpec.Trim() : "";
            if (spec.Length > 0)
            {
                try
                {
                    if (!spec.Contains("://")) spec = "http://" + spec;
                    Uri pUri;
                    if (Uri.TryCreate(spec, UriKind.Absolute, out pUri))
                    {
                        wc.Proxy = new WebProxy(pUri, true);
                    }
                }
                catch { }
            }
            return wc;
        }

        private string DownloadText(string url)
        {
            using (var wc = CreateWebClient("CleanSearchDesktop/2.0 (Windows)"))
            {
                return wc.DownloadString(url);
            }
        }

        private List<RawResult> ParseSearxOrHtml(string url, string body)
        {
            string trimmed = body.TrimStart();
            if (trimmed.StartsWith("{"))
            {
                var ser = new JavaScriptSerializer();
                ser.MaxJsonLength = 20 * 1024 * 1024;
                var root = ser.DeserializeObject(body) as Dictionary<string, object>;
                if (root != null && root.ContainsKey("results"))
                {
                    var arr = root["results"] as object[];
                    if (arr != null)
                    {
                        var list = new List<RawResult>();
                        for (int i = 0; i < arr.Length; i++)
                        {
                            var o = arr[i] as Dictionary<string, object>;
                            if (o == null) continue;
                            var r = new RawResult();
                            r.Title = o.ContainsKey("title") && o["title"] != null ? o["title"].ToString() : "";
                            r.Url = o.ContainsKey("url") && o["url"] != null ? o["url"].ToString() : "";
                            r.Content = o.ContainsKey("content") && o["content"] != null ? o["content"].ToString() : "";
                            if (string.IsNullOrWhiteSpace(r.Url)) continue;
                            if (o.ContainsKey("engines") && o["engines"] is object[])
                            {
                                object[] engs = (object[])o["engines"];
                                for (int e = 0; e < engs.Length; e++)
                                {
                                    string en = engs[e].ToString();
                                    r.Engines.Add(en);
                                    r.EngineRanks[en] = i + 1;
                                }
                            }
                            if (r.Engines.Count == 0) { r.Engines.Add("upstream"); r.EngineRanks["upstream"] = i + 1; }
                            list.Add(r);
                        }
                        if (list.Count > 0) return list;
                    }
                }
            }
            return TextUtil.ParseHtmlPage(url, body);
        }

        private void AppendOperator(string snippet)
        {
            string cur = (queryBox.Text ?? "").Trim();
            if (cur.IndexOf(snippet, StringComparison.OrdinalIgnoreCase) >= 0) return;
            queryBox.Text = cur.Length == 0 ? snippet : (cur + " " + snippet);
            activeQuery = queryBox.Text;
            RerankAndRender();
        }

        private void RerankAndRender()
        {
            if (rawResults.Count == 0) return;
            int shieldMode = noiseShieldBox != null ? noiseShieldBox.SelectedIndex : 1; // 0=Off, 1=No Ads, 2=Strict
            int noiseCut = 0;
            var operatorFiltered = ApplyWebAndDarknetOperators(rawResults, activeQuery, shieldMode, out noiseCut);

            RankDiffSummary diff;
            double tau;
            var all = CleanSearchEngine.Rank(
                operatorFiltered, activeQuery, trec7Check.Checked, phoneticCheck.Checked,
                posFeedback, negFeedback, out diff, out tau);
            activeThreshold = tau;

            // Annotate network scope (.onion v3/v2, i2p, ipfs, gov, edu, academic) and noise tags
            foreach (var item in all)
            {
                bool hardAd, spam;
                string scope, onionVer, tag;
                ClassifyNoiseAndNetwork(item.Url, item.Domain, item.Title, item.Content, out hardAd, out spam, out scope, out onionVer, out tag);
                item.NetworkScope = scope;
                item.OnionVersion = onionVer;
                item.NoiseTag = tag;
            }

            rankedResults = highMatchCheck.Checked
                ? all.Where(r => r.Score.CalibratedProb >= 0.45).ToList()
                : all;

            if (resultSortBox != null && resultSortBox.SelectedIndex == 1)
            {
                rankedResults = rankedResults
                    .OrderBy(r => FileCatalogUtil.CategoryRank(FileCatalogUtil.Categorize(r.Extension, "a")))
                    .ThenBy(r => (r.Extension ?? "").ToLowerInvariant())
                    .ThenByDescending(r => r.Score.FinalScore)
                    .ToList();
            }
            else if (resultSortBox != null && resultSortBox.SelectedIndex == 2)
            {
                rankedResults = rankedResults
                    .OrderBy(r => (r.Domain ?? "").ToLowerInvariant())
                    .ThenByDescending(r => r.Score.FinalScore)
                    .ToList();
            }

            string prevId = (resultList.SelectedIndex >= 0 && resultList.SelectedIndex < rankedResults.Count)
                ? rankedResults[resultList.SelectedIndex].Id : null;

            resultList.BeginUpdate();
            resultList.Items.Clear();
            foreach (var r in rankedResults) resultList.Items.Add(r.Title);
            resultList.EndUpdate();

            if (rankedResults.Count > 0)
            {
                int idx = 0;
                if (prevId != null)
                {
                    int found = rankedResults.FindIndex(x => x.Id == prevId);
                    if (found >= 0) idx = found;
                }
                resultList.SelectedIndex = idx;
            }
            RenderDetail();
            labBox.Text = CleanSearchEngine.BuildExtractionReport(activeQuery, rankedResults, activeThreshold);
            string cutNote = noiseCut > 0 ? (" | " + noiseCut + " noise cut") : "";
            statusLabel.Text = string.Format(CultureInfo.InvariantCulture,
                "{0} ranked (from {1} raw{2}) | {3}ms | Kendall tau={4:F2} (UP {5} / DN {6}) | Rocchio +{7}/-{8}",
                rankedResults.Count, rawResults.Count, cutNote, lastLatencyMs,
                diff.KendallTau, diff.MovedUp, diff.MovedDown, posFeedback.Count, negFeedback.Count);
        }

        private static readonly Regex OnionV3Rx = new Regex("^(?:.+\\.)?([a-z2-7]{56})\\.onion$", RegexOptions.IgnoreCase | RegexOptions.Compiled);
        private static readonly Regex OnionV2Rx = new Regex("^(?:.+\\.)?([a-z2-7]{16})\\.onion$", RegexOptions.IgnoreCase | RegexOptions.Compiled);
        private static readonly Regex WinOpRx = new Regex("(-?site:|filetype:|ext:|-?intitle:|-?inurl:|-?intext:|-?tld:|net:|onion:|source:)([^\\s\"()]+)", RegexOptions.IgnoreCase | RegexOptions.Compiled);

        private static void ClassifyNoiseAndNetwork(string url, string host, string title, string snippet, out bool hardAd, out bool spam, out string scope, out string onionVer, out string tag)
        {
            hardAd = false; spam = false; scope = "clearnet"; onionVer = ""; tag = "";
            string u = (url ?? "").ToLowerInvariant();
            string h = (host ?? "").ToLowerInvariant();
            string t = (title ?? "").ToLowerInvariant();
            string s = (snippet ?? "").ToLowerInvariant();

            if (h.EndsWith(".onion"))
            {
                scope = "onion";
                if (OnionV3Rx.IsMatch(h)) onionVer = "v3";
                else if (OnionV2Rx.IsMatch(h)) { onionVer = "v2"; spam = true; tag = "Dead v2 .onion"; }
                else onionVer = "unknown";
            }
            else if (h.EndsWith(".i2p")) scope = "i2p";
            else if (h.EndsWith(".loki")) scope = "loki";
            else if (h.EndsWith(".ipfs") || u.Contains("/ipfs/") || h.EndsWith(".ipfs.dweb.link")) scope = "ipfs";
            else if (h.EndsWith(".gov") || h.EndsWith(".mil")) scope = "gov";
            else if (h.EndsWith(".edu") || h.Contains(".ac.")) scope = "edu";
            else if (h.Contains("arxiv.org") || h.Contains("semanticscholar.org") || h.Contains("dl.acm.org") || h.Contains("nist.gov") || h.Contains("pubmed.ncbi")) scope = "academic";

            string[] adHosts = new string[] { "doubleclick.net", "googleadservices.com", "taboola.com", "outbrain.com", "clickbank.net", "skimresources.com", "shareasale.com", "awin1.com" };
            foreach (string ah in adHosts) { if (h == ah || h.EndsWith("." + ah)) { hardAd = true; tag = "Ad Redirect"; break; } }

            if (u.Contains("/sponsored/") || u.Contains("/advertorial/") || u.Contains("gclid=") || u.Contains("msclkid=") || u.Contains("aff_id=") || u.Contains("affiliate=") || t.Contains("[ad]") || s.Contains("earn a commission") || s.Contains("sponsored post"))
            {
                hardAd = true;
                if (tag.Length == 0) tag = "Sponsored";
            }

            string[] farmHosts = new string[] { "pinterest.com", "quora.com", "retailmenot.com", "coupons.com", "ehow.com", "answers.com", "listverse.com", "softonic.com" };
            foreach (string fh in farmHosts) { if (h == fh || h.EndsWith("." + fh)) { spam = true; if (tag.Length == 0) tag = "SEO Farm"; break; } }

            if (t.Contains("coupon code") || t.Contains("promo code") || t.Contains("buy now") || Regex.IsMatch(t, "\\btop\\s+(?:5|10|15|20)\\s+best\\b"))
            {
                spam = true;
                if (tag.Length == 0) tag = "Clickbait";
            }
        }

        private static List<RawResult> ApplyWebAndDarknetOperators(List<RawResult> input, string rawQuery, int shieldMode, out int noiseCut)
        {
            noiseCut = 0;
            var incSites = new List<string>();
            var excSites = new List<string>();
            var incExts = new List<string>();
            var incTitle = new List<string>();
            var excTitle = new List<string>();
            var incUrl = new List<string>();
            var excUrl = new List<string>();
            var incTld = new List<string>();
            var excTld = new List<string>();
            var netScopes = new List<string>();
            string onionReq = "";
            bool primaryOnly = false;
            var excWords = new List<string>();

            MatchCollection mc = WinOpRx.Matches(rawQuery ?? "");
            foreach (Match m in mc)
            {
                string op = m.Groups[1].Value.ToLowerInvariant();
                string val = m.Groups[2].Value.Trim().ToLowerInvariant();
                if (val.StartsWith("www.")) val = val.Substring(4);
                if (val.Length == 0) continue;
                if (op == "site:") incSites.Add(val);
                else if (op == "-site:") excSites.Add(val);
                else if (op == "filetype:" || op == "ext:") incExts.Add(val.TrimStart('.'));
                else if (op == "intitle:") incTitle.Add(val);
                else if (op == "-intitle:") excTitle.Add(val);
                else if (op == "inurl:") incUrl.Add(val);
                else if (op == "-inurl:") excUrl.Add(val);
                else if (op == "tld:") incTld.Add(val.TrimStart('.'));
                else if (op == "-tld:") excTld.Add(val.TrimStart('.'));
                else if (op == "net:") netScopes.Add(val.TrimStart('.'));
                else if (op == "onion:" && (val == "v3" || val == "v2")) { onionReq = val; if (!netScopes.Contains("onion")) netScopes.Add("onion"); }
                else if (op == "source:" && (val == "primary" || val == "original")) primaryOnly = true;
            }
            string cleaned = WinOpRx.Replace(rawQuery ?? "", " ");
            foreach (string part in cleaned.Split(new char[] { ' ', '\t' }, StringSplitOptions.RemoveEmptyEntries))
            {
                if (part.StartsWith("-") && part.Length > 1 && !part.Contains(":")) excWords.Add(part.Substring(1).ToLowerInvariant());
            }

            var output = new List<RawResult>();
            foreach (var r in input)
            {
                string h = TextUtil.ExtractHost(r.Url).ToLowerInvariant();
                string u = (r.Url ?? "").ToLowerInvariant();
                string t = (r.Title ?? "").ToLowerInvariant();
                string c = (r.Content ?? "").ToLowerInvariant();
                string comb = t + " " + c + " " + u;
                string ext = (FileCatalogUtil.DetectExtension(r.Url) ?? "").ToLowerInvariant();
                int dot = h.LastIndexOf('.');
                string tld = dot >= 0 && dot < h.Length - 1 ? h.Substring(dot + 1) : "";

                bool hardAd, spam;
                string scope, onionVer, tag;
                ClassifyNoiseAndNetwork(r.Url, h, r.Title, r.Content, out hardAd, out spam, out scope, out onionVer, out tag);

                if (shieldMode >= 1 && hardAd) { noiseCut++; continue; }
                if (shieldMode >= 2 && spam) { noiseCut++; continue; }

                if (incSites.Count > 0 && !incSites.Any(s => h == s || h.EndsWith("." + s))) continue;
                if (excSites.Any(s => h == s || h.EndsWith("." + s))) continue;
                if (incTld.Count > 0 && !incTld.Any(x => tld == x || h.EndsWith("." + x))) continue;
                if (excTld.Any(x => tld == x || h.EndsWith("." + x))) continue;
                if (incExts.Count > 0 && !incExts.Any(x => ext == x || u.Contains("." + x))) continue;
                if (incTitle.Any(x => !t.Contains(x))) continue;
                if (excTitle.Any(x => t.Contains(x))) continue;
                if (incUrl.Any(x => !u.Contains(x))) continue;
                if (excUrl.Any(x => u.Contains(x))) continue;
                if (excWords.Any(x => comb.Contains(x))) continue;
                if (netScopes.Count > 0 && !netScopes.Any(ns => ns == "clearnet" ? (scope != "onion" && scope != "i2p" && scope != "loki") : scope == ns)) continue;
                if (onionReq.Length > 0 && onionVer != onionReq) continue;
                if (primaryOnly && (h.StartsWith("amp.") || h.Contains("ampproject.org") || h.Contains("archive.today"))) continue;

                output.Add(r);
            }
            return output;
        }

        private void RenderDetail()
        {
            if (resultList.SelectedIndex < 0 || resultList.SelectedIndex >= rankedResults.Count)
            {
                detailBox.Text = "Select a result to inspect its BM25F, RRF, TREC-7, Phonetic, and Rocchio score breakdown.";
                return;
            }
            RankedResult r = rankedResults[resultList.SelectedIndex];
            ScoreBreakdown s = r.Score;
            var sb = new StringBuilder();
            sb.AppendLine(r.Title);
            sb.AppendLine(r.Url);
            sb.AppendLine("Engines: " + string.Join(", ", r.Engines.ToArray()));
            string scopeInfo = r.NetworkScope + (r.OnionVersion.Length > 0 ? (" (" + r.OnionVersion + ")") : "");
            sb.AppendLine("Network Scope: " + scopeInfo + (r.NoiseTag.Length > 0 ? ("  |  Flag: " + r.NoiseTag) : "  |  Clean"));
            sb.AppendLine("CLARIT Tier: " + s.Tier + " (P(rel)=" + (s.CalibratedProb * 100.0).ToString("F1", CultureInfo.InvariantCulture) + "%)");
            sb.AppendLine("Rank Delta vs BM25F+RRF: " + (s.RankDelta >= 0 ? "+" : "") + s.RankDelta);
            sb.AppendLine();
            sb.AppendLine("--- Score Breakdown ---");
            sb.AppendLine(string.Format(CultureInfo.InvariantCulture, "Final Score       : {0:F3}", s.FinalScore));
            sb.AppendLine(string.Format(CultureInfo.InvariantCulture, "BM25F Lexical     : {0:F3}", s.Bm25f));
            sb.AppendLine(string.Format(CultureInfo.InvariantCulture, "RRF Consensus     : {0:F3}", s.Rrf));
            sb.AppendLine(string.Format(CultureInfo.InvariantCulture, "BBN HMM LM        : {0:F3}", s.HmmLm));
            sb.AppendLine(string.Format(CultureInfo.InvariantCulture, "JHU Char 4-Gram   : {0:F3}", s.CharNgram));
            sb.AppendLine(string.Format(CultureInfo.InvariantCulture, "Phonetic SDR/OCR  : {0:F3}", s.Phonetic));
            sb.AppendLine(string.Format(CultureInfo.InvariantCulture, "Rocchio Feedback  : {0:+0.000;-0.000;0.000}", s.RocchioDelta));
            sb.AppendLine(string.Format(CultureInfo.InvariantCulture, "Query Coverage    : {0}/{1}", s.MatchedTerms, s.TotalTerms));
            sb.AppendLine();
            sb.AppendLine("--- Snippet ---");
            sb.AppendLine(r.Content);
            detailBox.Text = sb.ToString();
        }

        private void ToggleFeedback(bool positive)
        {
            if (resultList.SelectedIndex < 0 || resultList.SelectedIndex >= rankedResults.Count) return;
            string id = rankedResults[resultList.SelectedIndex].Id;
            if (positive)
            {
                if (!posFeedback.Add(id)) posFeedback.Remove(id);
                negFeedback.Remove(id);
            }
            else
            {
                if (!negFeedback.Add(id)) negFeedback.Remove(id);
                posFeedback.Remove(id);
            }
            RerankAndRender();
        }

        private void OpenSelected()
        {
            if (resultList.SelectedIndex < 0 || resultList.SelectedIndex >= rankedResults.Count) return;
            string safe = TextUtil.SafeUrl(rankedResults[resultList.SelectedIndex].Url);
            if (safe != null)
            {
                try { Process.Start(safe); } catch { }
            }
        }

        private void BookmarkSelected()
        {
            if (resultList.SelectedIndex < 0 || resultList.SelectedIndex >= rankedResults.Count) return;
            RankedResult r = rankedResults[resultList.SelectedIndex];
            if (!bookmarks.Any(b => b.Url == r.Url))
            {
                bookmarks.Insert(0, new BookmarkItem { Url = r.Url, Title = r.Title, Domain = r.Domain });
                SaveLibrary();
                RefreshLibraryUi();
                statusLabel.Text = "Bookmarked: " + r.Title;
            }
        }

        private void SaveMonitor()
        {
            string q = activeDirectUrl != null ? activeDirectUrl : activeQuery;
            if (string.IsNullOrWhiteSpace(q)) return;
            monitors.RemoveAll(m => m.QueryOrUrl == q);
            monitors.Insert(0, new TopicMonitor
            {
                Id = Guid.NewGuid().ToString(),
                Name = q.Length > 48 ? q.Substring(0, 48) : q,
                QueryOrUrl = q,
                Threshold = activeThreshold,
                MatchCount = rankedResults.Count(r => r.Score.CalibratedProb >= 0.45)
            });
            SaveLibrary();
            RefreshLibraryUi();
            statusLabel.Text = "Saved CLARIT Topic Monitor: " + q;
        }

        private void RefreshLibraryUi()
        {
            libraryList.Items.Clear();
            foreach (var m in monitors)
            {
                libraryList.Items.Add("[MONITOR] " + m.Name + " (tau*=" + m.Threshold.ToString("F2", CultureInfo.InvariantCulture) + ", " + m.MatchCount + " high)");
            }
            foreach (var b in bookmarks)
            {
                libraryList.Items.Add("[BOOKMARK] " + b.Title + " (" + b.Domain + ")");
            }
        }

        private void ActivateLibraryItem()
        {
            int idx = libraryList.SelectedIndex;
            if (idx < 0) return;
            if (idx < monitors.Count)
            {
                queryBox.Text = monitors[idx].QueryOrUrl;
                ExecuteSearch();
            }
            else
            {
                int bIdx = idx - monitors.Count;
                if (bIdx >= 0 && bIdx < bookmarks.Count)
                {
                    string safe = TextUtil.SafeUrl(bookmarks[bIdx].Url);
                    if (safe != null) { try { Process.Start(safe); } catch { } }
                }
            }
        }

        private void DeleteLibraryItem()
        {
            int idx = libraryList.SelectedIndex;
            if (idx < 0) return;
            if (idx < monitors.Count) monitors.RemoveAt(idx);
            else
            {
                int bIdx = idx - monitors.Count;
                if (bIdx >= 0 && bIdx < bookmarks.Count) bookmarks.RemoveAt(bIdx);
            }
            SaveLibrary();
            RefreshLibraryUi();
        }

        private void RefreshAssetsUi()
        {
            if (assetListBox == null) return;
            string q = assetFilterBox != null ? assetFilterBox.Text.Trim().ToLowerInvariant() : "";
            string cat = (assetCategoryBox != null && assetCategoryBox.SelectedIndex > 0)
                ? assetCategoryBox.SelectedItem.ToString() : "All";
            int sortIdx = assetSortBox != null ? assetSortBox.SelectedIndex : 1;

            var list = new List<AssetItem>();
            for (int i = 0; i < discoveredAssets.Count; i++)
            {
                AssetItem a = discoveredAssets[i];
                if (cat != "All" && !string.Equals(a.Category, cat, StringComparison.OrdinalIgnoreCase)) continue;
                if (q.Length > 0)
                {
                    bool hit = (a.FileName ?? "").ToLowerInvariant().Contains(q) ||
                               (a.Extension ?? "").ToLowerInvariant().Contains(q) ||
                               (a.Domain ?? "").ToLowerInvariant().Contains(q) ||
                               (a.Url ?? "").ToLowerInvariant().Contains(q) ||
                               (a.SourceTag ?? "").ToLowerInvariant().Contains(q) ||
                               (a.AnchorText ?? "").ToLowerInvariant().Contains(q);
                    if (!hit) continue;
                }
                list.Add(a);
            }

            if (sortIdx == 0) list = list.OrderBy(a => a.DiscoveredOrder).ToList();
            else if (sortIdx == 1) list = list.OrderBy(a => FileCatalogUtil.CategoryRank(a.Category)).ThenBy(a => a.Extension).ThenBy(a => a.FileName.ToLowerInvariant()).ToList();
            else if (sortIdx == 2) list = list.OrderBy(a => a.Extension.ToLowerInvariant()).ThenBy(a => a.FileName.ToLowerInvariant()).ToList();
            else if (sortIdx == 3) list = list.OrderBy(a => a.FileName.ToLowerInvariant()).ToList();
            else if (sortIdx == 4) list = list.OrderBy(a => a.Domain.ToLowerInvariant()).ThenBy(a => a.Extension).ThenBy(a => a.FileName.ToLowerInvariant()).ToList();
            else if (sortIdx == 5) list = list.OrderBy(a => a.SourceTag.ToLowerInvariant()).ThenBy(a => a.Extension).ThenBy(a => a.FileName.ToLowerInvariant()).ToList();

            filteredAssets = list;
            assetListBox.BeginUpdate();
            assetListBox.Items.Clear();
            for (int i = 0; i < filteredAssets.Count; i++)
            {
                AssetItem a = filteredAssets[i];
                assetListBox.Items.Add(string.Format(CultureInfo.InvariantCulture,
                    "[.{0}] [{1}] {2}  --  {3}",
                    a.Extension.ToUpperInvariant(), a.SourceTag, a.FileName, a.Domain));
            }
            assetListBox.EndUpdate();
        }

        private string GetDownloadsDir()
        {
            string userProfile = Environment.GetFolderPath(Environment.SpecialFolder.UserProfile);
            string dir = Path.Combine(userProfile, "Downloads", "CleanSearch");
            Directory.CreateDirectory(dir);
            return dir;
        }

        private void OpenSelectedAsset()
        {
            int idx = assetListBox.SelectedIndex;
            if (idx < 0 || idx >= filteredAssets.Count) return;
            string safe = TextUtil.SafeUrl(filteredAssets[idx].Url);
            if (safe != null) { try { Process.Start(safe); } catch { } }
        }

        private void DownloadSelectedAsset()
        {
            if (isDownloadingAssets) return;
            int idx = assetListBox.SelectedIndex;
            if (idx < 0 || idx >= filteredAssets.Count) return;
            DownloadBatchAsync(new List<AssetItem> { filteredAssets[idx] });
        }

        private void DownloadFilteredAssets()
        {
            if (isDownloadingAssets || filteredAssets.Count == 0) return;
            DownloadBatchAsync(new List<AssetItem>(filteredAssets.Take(100).ToList()));
        }

        private void DownloadBatchAsync(List<AssetItem> items)
        {
            isDownloadingAssets = true;
            downloadSelectedBtn.Enabled = false;
            downloadAllBtn.Enabled = false;
            string baseDir = GetDownloadsDir();
            statusLabel.Text = "Downloading " + items.Count + " file(s) to " + baseDir + " ...";

            Task.Run(delegate
            {
                int ok = 0;
                int failed = 0;
                for (int i = 0; i < items.Count; i++)
                {
                    AssetItem a = items[i];
                    try
                    {
                        string domainDir = FileCatalogUtil.SanitizePathSegment(string.IsNullOrEmpty(a.Domain) ? "site" : a.Domain);
                        string catDir = FileCatalogUtil.SanitizePathSegment(a.Category);
                        string targetDir = Path.Combine(baseDir, domainDir, catDir);
                        Directory.CreateDirectory(targetDir);
                        string dest = Path.Combine(targetDir, FileCatalogUtil.SanitizePathSegment(a.FileName));
                        int dup = 2;
                        string stem = Path.GetFileNameWithoutExtension(dest);
                        string ext = Path.GetExtension(dest);
                        while (File.Exists(dest))
                        {
                            dest = Path.Combine(targetDir, stem + "_" + dup + ext);
                            dup++;
                        }
                        using (var wc = CreateWebClient("CleanSearchDesktop/2.0 (Windows Downloader)"))
                        {
                            wc.DownloadFile(a.Url, dest);
                        }
                        ok++;
                    }
                    catch
                    {
                        failed++;
                    }
                    int done = i + 1;
                    int okSnap = ok;
                    int failSnap = failed;
                    this.BeginInvoke((Action)delegate
                    {
                        statusLabel.Text = "Downloaded " + done + "/" + items.Count + " (" + okSnap + " saved, " + failSnap + " skipped)";
                    });
                }

                this.BeginInvoke((Action)delegate
                {
                    isDownloadingAssets = false;
                    downloadSelectedBtn.Enabled = true;
                    downloadAllBtn.Enabled = true;
                    statusLabel.Text = "Saved " + ok + " file(s) to " + baseDir + (failed > 0 ? (" (" + failed + " skipped)") : "");
                });
            });
        }

        private void CopyFilteredAssetUrls()
        {
            if (filteredAssets.Count == 0) return;
            var sb = new StringBuilder();
            for (int i = 0; i < filteredAssets.Count; i++) sb.AppendLine(filteredAssets[i].Url);
            Clipboard.SetText(sb.ToString());
            statusLabel.Text = "Copied " + filteredAssets.Count + " URL(s) to clipboard.";
        }

        private void ExportAssetsCsv()
        {
            if (filteredAssets.Count == 0) return;
            try
            {
                string dir = GetDownloadsDir();
                string csvPath = Path.Combine(dir, "cleansearch_links_" + DateTime.Now.ToString("yyyyMMdd_HHmmss", CultureInfo.InvariantCulture) + ".csv");
                File.WriteAllText(csvPath, FileCatalogUtil.ToCsv(filteredAssets), Encoding.UTF8);
                statusLabel.Text = "Exported " + filteredAssets.Count + " items to " + csvPath;
            }
            catch (Exception ex)
            {
                statusLabel.Text = "CSV export error: " + ex.Message;
            }
        }

        private void PreviewSelectedResult()
        {
            if (resultList.SelectedIndex < 0 || resultList.SelectedIndex >= rankedResults.Count) return;
            RankedResult r = rankedResults[resultList.SelectedIndex];
            string ext = string.IsNullOrEmpty(r.Extension) ? FileCatalogUtil.InferExtension(r.Url, "a") : r.Extension;
            var item = new AssetItem();
            item.Url = r.Url;
            item.Extension = ext;
            item.Category = FileCatalogUtil.Categorize(ext, "a");
            item.SourceTag = "result";
            item.FileName = FileCatalogUtil.SuggestFileName(r.Url, ext);
            item.Domain = r.Domain;
            item.AnchorText = r.Title;
            var list = new List<AssetItem> { item };
            OpenFilePreviewAt(list, 0);
        }

        private void PreviewSelectedAsset()
        {
            int idx = assetListBox.SelectedIndex;
            if (idx < 0 || idx >= filteredAssets.Count) return;
            OpenFilePreviewAt(new List<AssetItem>(filteredAssets), idx);
        }

        private void StepPreview(int delta)
        {
            int next = previewContextIndex + delta;
            if (next < 0 || next >= previewContextList.Count) return;
            OpenFilePreviewAt(previewContextList, next);
        }

        private void CyclePreviewBackdrop()
        {
            previewBackdropMode = (previewBackdropMode + 1) % 3;
            if (previewBackdropMode == 1)
            {
                previewPictureBox.BackColor = Color.Black;
                previewBackdropBtn.Text = "Backdrop: Dark";
            }
            else if (previewBackdropMode == 2)
            {
                previewPictureBox.BackColor = Color.White;
                previewBackdropBtn.Text = "Backdrop: Light";
            }
            else
            {
                previewPictureBox.BackColor = Color.FromArgb(236, 240, 246);
                previewBackdropBtn.Text = "Backdrop: Auto";
            }
        }

        private void TogglePreviewZoom()
        {
            previewZoomActual = !previewZoomActual;
            previewPictureBox.SizeMode = previewZoomActual ? PictureBoxSizeMode.CenterImage : PictureBoxSizeMode.Zoom;
            previewZoomBtn.Text = previewZoomActual ? "Zoom: 1:1" : "Zoom: Fit";
        }

        private void FindNextInPreview()
        {
            string q = previewFindBox.Text;
            if (string.IsNullOrEmpty(q) || !previewTextBox.Visible || string.IsNullOrEmpty(previewTextBox.Text)) return;
            int idx = previewTextBox.Text.IndexOf(q, previewFindOffset, StringComparison.OrdinalIgnoreCase);
            if (idx < 0 && previewFindOffset > 0)
            {
                idx = previewTextBox.Text.IndexOf(q, 0, StringComparison.OrdinalIgnoreCase);
            }
            if (idx >= 0)
            {
                previewTextBox.Focus();
                previewTextBox.Select(idx, q.Length);
                previewTextBox.ScrollToCaret();
                previewFindOffset = idx + q.Length;
                statusLabel.Text = "Match found at offset " + idx;
            }
            else
            {
                statusLabel.Text = "No match for \"" + q + "\" in preview.";
            }
        }

        private void OpenFilePreviewAt(List<AssetItem> list, int index)
        {
            if (index < 0 || index >= list.Count) return;
            previewContextList = list;
            previewContextIndex = index;
            previewFindOffset = 0;
            AssetItem item = list[index];
            inspectorTabs.SelectedTab = tabPreview;
            previewPrevBtn.Enabled = index > 0;
            previewNextBtn.Enabled = index < list.Count - 1;
            previewMetaLabel.Text = string.Format(CultureInfo.InvariantCulture, "[{0}/{1}] Loading {2} ...", index + 1, list.Count, item.FileName);
            previewPictureBox.Visible = false;
            previewTextBox.Visible = true;
            previewTextBox.Text = "Loading preview for " + item.Url + " ...";

            Task.Run(delegate
            {
                try
                {
                    using (var wc = CreateWebClient("CleanSearchDesktop/2.0 (Windows File Previewer)"))
                    {
                        byte[] data = wc.DownloadData(item.Url);
                        string contentType = wc.ResponseHeaders != null ? (wc.ResponseHeaders["Content-Type"] ?? "") : "";
                        string lowerCt = contentType.ToLowerInvariant();
                        string ext = (item.Extension ?? "").ToLowerInvariant();
                        string magic = SniffMagicBytes(data);
                        bool isImage = lowerCt.StartsWith("image/") && !lowerCt.Contains("svg");
                        if (!isImage)
                        {
                            isImage = (ext == "png" || ext == "jpg" || ext == "jpeg" || ext == "gif" || ext == "bmp" || ext == "ico");
                        }

                        if (isImage)
                        {
                            Image loadedImg = null;
                            try
                            {
                                using (var ms = new MemoryStream(data))
                                {
                                    using (var raw = Image.FromStream(ms))
                                    {
                                        loadedImg = new Bitmap(raw);
                                    }
                                }
                            }
                            catch { loadedImg = null; }

                            if (loadedImg != null)
                            {
                                this.BeginInvoke((Action)delegate
                                {
                                    if (previewPictureBox.Image != null) { previewPictureBox.Image.Dispose(); }
                                    previewPictureBox.Image = loadedImg;
                                    previewPictureBox.Visible = true;
                                    previewTextBox.Visible = false;
                                    previewMetaLabel.Text = string.Format(CultureInfo.InvariantCulture,
                                        "[{0}/{1}] {2} | {3}x{4}px | {5} KB | {6}",
                                        index + 1, list.Count, item.FileName, loadedImg.Width, loadedImg.Height,
                                        Math.Max(1, data.Length / 1024), string.IsNullOrEmpty(magic) ? lowerCt : magic);
                                });
                                return;
                            }
                        }

                        bool isBinary = (ext == "pdf" || ext == "zip" || ext == "gz" || ext == "7z" || ext == "rar" ||
                                         ext == "exe" || ext == "msi" || ext == "woff" || ext == "woff2" || ext == "ttf" ||
                                         ext == "mp3" || ext == "mp4" || ext == "webm" || ext == "wasm" ||
                                         lowerCt.StartsWith("video/") || lowerCt.StartsWith("audio/") ||
                                         lowerCt.StartsWith("font/") || lowerCt.Contains("pdf") || lowerCt.Contains("zip"));

                        string displayBody;
                        if (isBinary)
                        {
                            var sbHex = new StringBuilder();
                            sbHex.AppendLine("Binary File Inspector (Safe passive preview — never executes)");
                            sbHex.AppendLine("File      : " + item.FileName);
                            sbHex.AppendLine("URL       : " + item.Url);
                            sbHex.AppendLine("MIME Type : " + (string.IsNullOrEmpty(lowerCt) ? "unknown" : lowerCt));
                            sbHex.AppendLine("Size      : " + data.Length.ToString("N0", CultureInfo.InvariantCulture) + " bytes");
                            sbHex.AppendLine("Signature : " + (string.IsNullOrEmpty(magic) ? "Unrecognized binary header" : magic));
                            sbHex.AppendLine();
                            sbHex.AppendLine("First 48 bytes (HEX):");
                            int nBytes = Math.Min(48, data.Length);
                            for (int b = 0; b < nBytes; b++)
                            {
                                sbHex.Append(data[b].ToString("X2", CultureInfo.InvariantCulture)).Append(' ');
                                if ((b + 1) % 16 == 0) sbHex.AppendLine();
                            }
                            sbHex.AppendLine();
                            sbHex.AppendLine("Click 'Save File' to download to Downloads\\CleanSearch or 'Open in Browser'.");
                            displayBody = sbHex.ToString();
                        }
                        else
                        {
                            int maxBytes = Math.Min(data.Length, 256 * 1024);
                            displayBody = Encoding.UTF8.GetString(data, 0, maxBytes);
                            if (data.Length > maxBytes)
                            {
                                displayBody += "\r\n\r\n... [Preview capped at first 256 KB. Click Save File for full content.]";
                            }
                        }

                        string metaTxt = string.Format(CultureInfo.InvariantCulture,
                            "[{0}/{1}] {2} | {3} KB | {4}",
                            index + 1, list.Count, item.FileName, Math.Max(1, data.Length / 1024),
                            string.IsNullOrEmpty(magic) ? (string.IsNullOrEmpty(lowerCt) ? ext : lowerCt) : magic);

                        this.BeginInvoke((Action)delegate
                        {
                            previewPictureBox.Visible = false;
                            previewTextBox.Visible = true;
                            previewTextBox.Text = displayBody;
                            if (!isBinary) ApplySyntaxHighlight(ext);
                            previewMetaLabel.Text = metaTxt;
                        });
                    }
                }
                catch (Exception ex)
                {
                    this.BeginInvoke((Action)delegate
                    {
                        previewPictureBox.Visible = false;
                        previewTextBox.Visible = true;
                        previewTextBox.Text = "Preview failed: " + ex.Message + "\r\nURL: " + item.Url;
                        previewMetaLabel.Text = "[" + (index + 1) + "/" + list.Count + "] Error loading " + item.FileName;
                    });
                }
            });
        }

        private static string SniffMagicBytes(byte[] b)
        {
            if (b == null || b.Length < 4) return "";
            if (b[0] == 0x89 && b[1] == 0x50 && b[2] == 0x4E && b[3] == 0x47) return "PNG Image";
            if (b[0] == 0xFF && b[1] == 0xD8 && b[2] == 0xFF) return "JPEG Image";
            if (b[0] == 0x47 && b[1] == 0x49 && b[2] == 0x46 && b[3] == 0x38) return "GIF Image";
            if (b[0] == 0x25 && b[1] == 0x50 && b[2] == 0x44 && b[3] == 0x46) return "PDF Document";
            if (b[0] == 0x50 && b[1] == 0x4B && (b[2] == 0x03 || b[2] == 0x05)) return "ZIP / Office Archive";
            if (b[0] == 0x1F && b[1] == 0x8B) return "GZIP Archive";
            if (b[0] == 0x00 && b[1] == 0x61 && b[2] == 0x73 && b[3] == 0x6D) return "WebAssembly (WASM)";
            if (b[0] == 0x77 && b[1] == 0x4F && b[2] == 0x46 && b[3] == 0x32) return "WOFF2 Font";
            if (b[0] == 0x4D && b[1] == 0x5A) return "Windows PE Binary";
            if (b.Length >= 12 && b[0] == 0x52 && b[1] == 0x49 && b[2] == 0x46 && b[3] == 0x46 &&
                b[8] == 0x57 && b[9] == 0x45 && b[10] == 0x42 && b[11] == 0x50) return "WebP Image";
            return "";
        }

        private void LoadLibrary()
        {
            if (!File.Exists(storagePath)) return;
            try
            {
                var ser = new JavaScriptSerializer();
                var root = ser.DeserializeObject(File.ReadAllText(storagePath)) as Dictionary<string, object>;
                if (root == null) return;
                if (root.ContainsKey("bookmarks") && root["bookmarks"] is object[])
                {
                    foreach (object item in (object[])root["bookmarks"])
                    {
                        var d = item as Dictionary<string, object>;
                        if (d != null) bookmarks.Add(new BookmarkItem { Url = "" + d["Url"], Title = "" + d["Title"], Domain = "" + d["Domain"] });
                    }
                }
                if (root.ContainsKey("monitors") && root["monitors"] is object[])
                {
                    foreach (object item in (object[])root["monitors"])
                    {
                        var d = item as Dictionary<string, object>;
                        if (d != null) monitors.Add(new TopicMonitor
                        {
                            Id = "" + d["Id"],
                            Name = "" + d["Name"],
                            QueryOrUrl = "" + d["QueryOrUrl"],
                            Threshold = Convert.ToDouble(d["Threshold"], CultureInfo.InvariantCulture),
                            MatchCount = Convert.ToInt32(d["MatchCount"], CultureInfo.InvariantCulture)
                        });
                    }
                }
            }
            catch { }
        }

        private void SaveLibrary()
        {
            try
            {
                var ser = new JavaScriptSerializer();
                var root = new Dictionary<string, object>();
                root["bookmarks"] = bookmarks;
                root["monitors"] = monitors;
                File.WriteAllText(storagePath, ser.Serialize(root));
            }
            catch { }
        }

        private void LoadSettings()
        {
            try
            {
                if (!File.Exists(settingsPath)) return;
                var ser = new JavaScriptSerializer();
                var root = ser.DeserializeObject(File.ReadAllText(settingsPath)) as Dictionary<string, object>;
                if (root == null) return;
                if (root.ContainsKey("darkMode")) isDarkMode = Convert.ToBoolean(root["darkMode"]);
                if (root.ContainsKey("endpoint")) savedEndpoint = Convert.ToString(root["endpoint"]) ?? "https://searx.be";
                if (root.ContainsKey("proxy")) savedProxySpec = Convert.ToString(root["proxy"]) ?? "";
            }
            catch { }
        }

        private void SaveSettings()
        {
            try
            {
                var ser = new JavaScriptSerializer();
                var root = new Dictionary<string, object>();
                root["darkMode"] = isDarkMode;
                root["endpoint"] = endpointBox != null ? endpointBox.Text.Trim() : savedEndpoint;
                root["proxy"] = proxyBox != null ? proxyBox.Text.Trim() : savedProxySpec;
                File.WriteAllText(settingsPath, ser.Serialize(root));
            }
            catch { }
        }

        private void ApplyTheme()
        {
            Color bg = isDarkMode ? Color.FromArgb(18, 22, 30) : Color.FromArgb(245, 247, 250);
            Color surface = isDarkMode ? Color.FromArgb(28, 34, 46) : Color.White;
            Color statusBg = isDarkMode ? Color.FromArgb(22, 27, 36) : Color.FromArgb(236, 240, 246);
            Color fg = isDarkMode ? Color.FromArgb(232, 238, 247) : Color.FromArgb(20, 28, 45);
            this.BackColor = bg;
            this.ForeColor = fg;
            if (topPanelRef != null) topPanelRef.BackColor = bg;
            if (statusPanelRef != null) statusPanelRef.BackColor = statusBg;
            if (themeToggleBtn != null) themeToggleBtn.Text = isDarkMode ? "Light" : "Dark";
            ApplyThemeRecursive(this, bg, surface, fg);
            if (resultList != null) resultList.Invalidate();
        }

        private void ApplyThemeRecursive(Control parent, Color bg, Color surface, Color fg)
        {
            foreach (Control c in parent.Controls)
            {
                if (c is TextBox || c is RichTextBox || c is ListBox)
                {
                    c.BackColor = surface;
                    c.ForeColor = fg;
                }
                else if (c is Label || c is CheckBox)
                {
                    c.ForeColor = fg;
                }
                else if (c is Button)
                {
                    c.BackColor = isDarkMode ? Color.FromArgb(44, 52, 68) : SystemColors.Control;
                    c.ForeColor = fg;
                }
                else if (c is TabPage)
                {
                    c.BackColor = bg;
                    c.ForeColor = fg;
                }
                if (c.HasChildren) ApplyThemeRecursive(c, bg, surface, fg);
            }
        }

        private void ApplySyntaxHighlight(string ext)
        {
            try
            {
                string text = previewTextBox.Text;
                if (string.IsNullOrEmpty(text) || text.Length > 60000) return;
                previewTextBox.SuspendLayout();
                Color baseFg = isDarkMode ? Color.FromArgb(226, 232, 240) : Color.FromArgb(30, 41, 59);
                Color keyColor = isDarkMode ? Color.FromArgb(125, 211, 252) : Color.FromArgb(3, 105, 161);
                Color strColor = isDarkMode ? Color.FromArgb(134, 239, 172) : Color.FromArgb(21, 128, 61);
                Color commentColor = isDarkMode ? Color.FromArgb(148, 163, 184) : Color.FromArgb(100, 116, 139);
                Color kwColor = isDarkMode ? Color.FromArgb(196, 181, 253) : Color.FromArgb(109, 40, 217);

                previewTextBox.SelectAll();
                previewTextBox.SelectionColor = baseFg;

                string e = (ext ?? "").ToLowerInvariant();
                if (e == "json" || e == "geojson" || e == "map")
                {
                    ColorMatches(text, "\"(\\\\.|[^\"\\\\])*\"", strColor);
                    ColorMatches(text, "\"(\\\\.|[^\"\\\\])*\"\\s*:", keyColor);
                    ColorMatches(text, "\\b(true|false|null)\\b", kwColor);
                }
                else if (e == "html" || e == "htm" || e == "xml" || e == "svg")
                {
                    ColorMatches(text, "<[^>]+>", keyColor);
                    ColorMatches(text, "<!--[\\s\\S]*?-->", commentColor);
                }
                else if (e == "js" || e == "mjs" || e == "ts" || e == "css" || e == "scss")
                {
                    ColorMatches(text, "\\b(function|return|const|let|var|if|else|for|while|class|import|export|async|await|display|color|background|margin|padding)\\b", kwColor);
                    ColorMatches(text, "\"(\\\\.|[^\"\\\\])*\"|'(\\\\.|[^'\\\\])*'", strColor);
                    ColorMatches(text, "//[^\\r\\n]*|/\\*[\\s\\S]*?\\*/", commentColor);
                }
                previewTextBox.Select(0, 0);
                previewTextBox.ResumeLayout();
            }
            catch { }
        }

        private void ColorMatches(string text, string pattern, Color color)
        {
            MatchCollection mc = Regex.Matches(text, pattern);
            int limit = Math.Min(mc.Count, 350);
            for (int i = 0; i < limit; i++)
            {
                previewTextBox.Select(mc[i].Index, mc[i].Length);
                previewTextBox.SelectionColor = color;
            }
        }

        private void DownloadFilteredAssetsAsZip()
        {
            if (isDownloadingAssets || filteredAssets.Count == 0)
            {
                statusLabel.Text = "No assets to export as ZIP.";
                return;
            }
            var targets = filteredAssets.Take(80).ToList();
            string baseDir = GetDownloadsDir();
            Directory.CreateDirectory(baseDir);
            string zipPath = Path.Combine(baseDir, "cleansearch_bundle_" + DateTime.Now.ToString("yyyyMMdd_HHmmss", CultureInfo.InvariantCulture) + ".zip");
            isDownloadingAssets = true;
            downloadZipBtn.Enabled = false;
            statusLabel.Text = "Building ZIP bundle (" + targets.Count + " files)...";

            Task.Run(delegate
            {
                int ok = 0;
                int failed = 0;
                var used = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
                var manifest = new StringBuilder();
                try
                {
                    using (var fs = new FileStream(zipPath, FileMode.Create, FileAccess.Write))
                    using (var archive = new ZipArchive(fs, ZipArchiveMode.Create))
                    {
                        for (int i = 0; i < targets.Count; i++)
                        {
                            AssetItem a = targets[i];
                            try
                            {
                                using (var wc = CreateWebClient("CleanSearchDesktop/2.0 (Windows ZIP Bundler)"))
                                {
                                    byte[] bytes = wc.DownloadData(a.Url);
                                    if (bytes.Length > 6 * 1024 * 1024) throw new IOException("Too large");
                                    string entryName = FileCatalogUtil.SanitizePathSegment(a.Category) + "/" + FileCatalogUtil.SanitizePathSegment(a.FileName);
                                    int dup = 2;
                                    while (!used.Add(entryName))
                                    {
                                        entryName = FileCatalogUtil.SanitizePathSegment(a.Category) + "/" + dup + "_" + FileCatalogUtil.SanitizePathSegment(a.FileName);
                                        dup++;
                                    }
                                    ZipArchiveEntry entry = archive.CreateEntry(entryName, CompressionLevel.Optimal);
                                    using (var es = entry.Open())
                                    {
                                        es.Write(bytes, 0, bytes.Length);
                                    }
                                    manifest.AppendLine("[OK " + bytes.Length + " B] " + entryName + " <- " + a.Url);
                                    ok++;
                                }
                            }
                            catch
                            {
                                manifest.AppendLine("[FAILED] " + a.Url);
                                failed++;
                            }
                        }
                        ZipArchiveEntry mEntry = archive.CreateEntry("manifest.txt", CompressionLevel.Optimal);
                        using (var ms = new StreamWriter(mEntry.Open(), Encoding.UTF8))
                        {
                            ms.Write(manifest.ToString());
                        }
                    }
                }
                catch { }

                this.BeginInvoke((Action)delegate
                {
                    isDownloadingAssets = false;
                    downloadZipBtn.Enabled = true;
                    statusLabel.Text = "Saved ZIP (" + ok + " files, " + failed + " skipped): " + zipPath;
                });
            });
        }

        private void ExportHtmlDossier()
        {
            if (rankedResults.Count == 0)
            {
                statusLabel.Text = "Run a search before exporting an HTML dossier.";
                return;
            }
            string baseDir = GetDownloadsDir();
            Directory.CreateDirectory(baseDir);
            string filePath = Path.Combine(baseDir, "cleansearch_dossier_" + DateTime.Now.ToString("yyyyMMdd_HHmmss", CultureInfo.InvariantCulture) + ".html");
            var sb = new StringBuilder();
            string qEsc = WebUtility.HtmlEncode(activeQuery);
            sb.AppendLine("<!DOCTYPE html><html lang=\"en\"><head><meta charset=\"utf-8\"/><title>CleanSearch Dossier - " + qEsc + "</title>");
            sb.AppendLine("<style>body{font-family:Segoe UI,sans-serif;max-width:920px;margin:24px auto;padding:0 16px;background:#0f172a;color:#f1f5f9}.card{background:#1e293b;border:1px solid #334155;border-radius:10px;padding:12px 16px;margin:10px 0}a{color:#38bdf8;font-weight:600;text-decoration:none}.meta{color:#94a3b8;font-size:12px}</style></head><body>");
            sb.AppendLine("<h1>" + qEsc + "</h1><div class=\"meta\">CleanSearch Desktop Export &middot; " + rankedResults.Count + " sources</div>");
            double maxScore = Math.Max(0.01, rankedResults.Max(delegate(RankedResult x) { return x.Score.FinalScore; }));
            for (int i = 0; i < rankedResults.Count; i++)
            {
                RankedResult r = rankedResults[i];
                string safeUrl = TextUtil.SafeUrl(r.Url) ?? "#";
                int pct = Math.Max(2, Math.Min(100, (int)Math.Round((r.Score.FinalScore / maxScore) * 100.0)));
                sb.AppendLine("<div class=\"card\"><a href=\"" + WebUtility.HtmlEncode(safeUrl) + "\" target=\"_blank\" rel=\"noopener noreferrer\">" + (i + 1) + ". " + WebUtility.HtmlEncode(r.Title) + "</a>");
                sb.AppendLine("<div class=\"meta\">" + WebUtility.HtmlEncode(r.Url) + " &middot; Score " + r.Score.FinalScore.ToString("F2", CultureInfo.InvariantCulture) + "</div>");
                sb.AppendLine("<p>" + WebUtility.HtmlEncode(r.Content) + "</p>");
                sb.AppendLine("<div style=\"background:#334155;height:5px;border-radius:3px\"><div style=\"background:#38bdf8;height:5px;border-radius:3px;width:" + pct + "%\"></div></div></div>");
            }
            sb.AppendLine("</body></html>");
            File.WriteAllText(filePath, sb.ToString(), Encoding.UTF8);
            statusLabel.Text = "Exported HTML dossier: " + filePath;
        }

        private void InitTtsEngine()
        {
            try
            {
                ttsSynth = new SpeechSynthesizer();
                ttsSynth.SetOutputToDefaultAudioDevice();
                ttsSynth.SpeakCompleted += delegate
                {
                    if (!this.IsDisposed)
                    {
                        this.BeginInvoke(new Action(delegate
                        {
                            if (ttsStatusLabel != null) ttsStatusLabel.Text = "Playback finished.";
                        }));
                    }
                };

                var voices = new List<InstalledVoice>();
                foreach (InstalledVoice v in ttsSynth.GetInstalledVoices())
                {
                    if (v.Enabled) voices.Add(v);
                }

                // Prioritize Australian English (en-AU) voices first
                voices.Sort(delegate(InstalledVoice a, InstalledVoice b)
                {
                    bool aAu = string.Equals(a.VoiceInfo.Culture.Name, "en-AU", StringComparison.OrdinalIgnoreCase);
                    bool bAu = string.Equals(b.VoiceInfo.Culture.Name, "en-AU", StringComparison.OrdinalIgnoreCase);
                    if (aAu != bAu) return aAu ? -1 : 1;
                    bool aEn = a.VoiceInfo.Culture.TwoLetterISOLanguageName.Equals("en", StringComparison.OrdinalIgnoreCase);
                    bool bEn = b.VoiceInfo.Culture.TwoLetterISOLanguageName.Equals("en", StringComparison.OrdinalIgnoreCase);
                    if (aEn != bEn) return aEn ? -1 : 1;
                    return string.Compare(a.VoiceInfo.Name, b.VoiceInfo.Name, StringComparison.OrdinalIgnoreCase);
                });

                ttsVoiceBox.Items.Clear();
                ttsVoiceIds.Clear();
                bool hasAu = false;
                for (int i = 0; i < voices.Count; i++)
                {
                    VoiceInfo info = voices[i].VoiceInfo;
                    bool isAu = string.Equals(info.Culture.Name, "en-AU", StringComparison.OrdinalIgnoreCase);
                    if (isAu) hasAu = true;
                    string tag = isAu ? "[AU] " : ("[" + info.Culture.Name + "] ");
                    ttsVoiceBox.Items.Add(tag + info.Name);
                    ttsVoiceIds.Add(info.Name);
                }

                if (ttsVoiceBox.Items.Count > 0)
                {
                    ttsVoiceBox.SelectedIndex = 0;
                    ttsStatusLabel.Text = hasAu
                        ? ("Australian voice ready: " + ttsVoiceIds[0])
                        : "No en-AU voice installed in Windows Settings; using default voice.";
                }
                else
                {
                    ttsStatusLabel.Text = "No SAPI speech voices found.";
                }
            }
            catch (Exception ex)
            {
                if (ttsStatusLabel != null) ttsStatusLabel.Text = "TTS init error: " + ex.Message;
            }
        }

        private void ApplySelectedTtsSettings(SpeechSynthesizer synth)
        {
            if (ttsVoiceBox != null && ttsVoiceBox.SelectedIndex >= 0 && ttsVoiceBox.SelectedIndex < ttsVoiceIds.Count)
            {
                try { synth.SelectVoice(ttsVoiceIds[ttsVoiceBox.SelectedIndex]); } catch { }
            }
            int[] rates = new int[] { -4, -2, 0, 2, 4, 6 };
            int rIdx = ttsRateBox != null ? ttsRateBox.SelectedIndex : 2;
            if (rIdx < 0 || rIdx >= rates.Length) rIdx = 2;
            synth.Rate = rates[rIdx];
        }

        private void TtsSpeak()
        {
            if (ttsSynth == null) return;
            string text = ttsTranscriptBox.Text.Trim();
            if (text.Length == 0)
            {
                ttsStatusLabel.Text = "No text loaded to speak.";
                return;
            }
            try
            {
                ttsSynth.SpeakAsyncCancelAll();
                ttsSynth.SetOutputToDefaultAudioDevice();
                ApplySelectedTtsSettings(ttsSynth);
                ttsSynth.SpeakAsync(text);
                ttsStatusLabel.Text = "Speaking with " + (ttsVoiceBox.SelectedItem ?? "default voice") + "...";
            }
            catch (Exception ex)
            {
                ttsStatusLabel.Text = "Speak error: " + ex.Message;
            }
        }

        private void TtsPause()
        {
            try { if (ttsSynth != null) { ttsSynth.Pause(); ttsStatusLabel.Text = "Paused."; } } catch { }
        }

        private void TtsResume()
        {
            try { if (ttsSynth != null) { ttsSynth.Resume(); ttsStatusLabel.Text = "Resumed playback."; } } catch { }
        }

        private void TtsStop()
        {
            try { if (ttsSynth != null) { ttsSynth.SpeakAsyncCancelAll(); ttsStatusLabel.Text = "Stopped."; } } catch { }
        }

        private void LoadPreviewIntoTts()
        {
            inspectorTabs.SelectedTab = tabTts;
            if (previewContextIndex >= 0 && previewContextIndex < previewContextList.Count)
            {
                AssetItem item = previewContextList[previewContextIndex];
                ttsTitleBox.Text = item.FileName;
                if (string.Equals(item.Extension, "pdf", StringComparison.OrdinalIgnoreCase))
                {
                    LoadPdfUrlIntoTtsAsync(item.Url, item.FileName);
                    return;
                }
            }
            string raw = previewTextBox.Text.Trim();
            if (raw.Length > 0)
            {
                ttsTranscriptBox.Text = raw;
                ttsStatusLabel.Text = "Loaded preview text (" + raw.Length + " chars). Ready to speak or save .WAV.";
            }
        }

        private void LoadSelectedResultIntoTts()
        {
            if (resultList.SelectedIndex < 0 || resultList.SelectedIndex >= rankedResults.Count)
            {
                ttsStatusLabel.Text = "Select a search result in the left list first.";
                return;
            }
            RankedResult r = rankedResults[resultList.SelectedIndex];
            inspectorTabs.SelectedTab = tabTts;
            ttsTitleBox.Text = string.IsNullOrWhiteSpace(r.Title) ? "Document" : r.Title;
            bool isPdf = string.Equals(r.Extension, "pdf", StringComparison.OrdinalIgnoreCase) ||
                         (r.Url ?? "").Split('?')[0].EndsWith(".pdf", StringComparison.OrdinalIgnoreCase);

            if (isPdf)
            {
                LoadPdfUrlIntoTtsAsync(r.Url, r.Title);
                return;
            }

            ttsStatusLabel.Text = "Fetching & extracting readable HTML text...";
            Task.Run(delegate
            {
                string extracted = "";
                try
                {
                    string html = "";
                    using (var wc = CreateWebClient("CleanSearchDesktop/2.0 (Windows TTS Reader)"))
                    {
                        html = wc.DownloadString(r.Url);
                    }
                    extracted = StripHtmlForTts(html);
                }
                catch { }
                if (string.IsNullOrWhiteSpace(extracted))
                {
                    extracted = r.Title + "\r\n\r\n" + r.Content;
                }
                this.BeginInvoke(new Action(delegate
                {
                    ttsTranscriptBox.Text = extracted;
                    ttsStatusLabel.Text = "Loaded HTML document (" + extracted.Length + " chars). Ready to speak or save .WAV.";
                }));
            });
        }

        private void LoadPdfUrlIntoTtsAsync(string url, string title)
        {
            string safe = TextUtil.SafeUrl(url);
            if (safe == null)
            {
                ttsStatusLabel.Text = "Blocked unsafe PDF URL scheme (only HTTP/HTTPS allowed).";
                return;
            }
            ttsStatusLabel.Text = "Downloading & extracting text from PDF...";
            Task.Run(delegate
            {
                string text = "";
                string err = null;
                try
                {
                    using (var wc = CreateWebClient("CleanSearchDesktop/2.0 (Windows PDF Reader)"))
                    {
                        byte[] bytes = wc.DownloadData(safe);
                        if (bytes.Length > 20 * 1024 * 1024)
                            throw new IOException("PDF exceeds 20 MB safety cap.");
                        text = ExtractPdfTextFromBytes(bytes);
                    }
                }
                catch (Exception ex)
                {
                    err = ClassifyWindowsError(ex, "PDF download");
                }
                if (this.IsDisposed) return;
                this.BeginInvoke(new Action(delegate
                {
                    if (this.IsDisposed) return;
                    if (!string.IsNullOrWhiteSpace(text))
                    {
                        ttsTranscriptBox.Text = text;
                        ttsStatusLabel.Text = "Extracted PDF text (" + text.Length + " chars). Ready to speak or save .WAV.";
                    }
                    else
                    {
                        ttsStatusLabel.Text = "Could not extract PDF text: " + (err ?? "scanned or encrypted PDF");
                    }
                }));
            });
        }

        private void ExportTtsWavAsync()
        {
            string text = ttsTranscriptBox.Text.Trim();
            if (text.Length == 0)
            {
                ttsStatusLabel.Text = "Load text before exporting .WAV audio.";
                return;
            }
            string selectedVoice = (ttsVoiceBox != null && ttsVoiceBox.SelectedIndex >= 0 && ttsVoiceBox.SelectedIndex < ttsVoiceIds.Count)
                ? ttsVoiceIds[ttsVoiceBox.SelectedIndex] : null;
            int[] rates = new int[] { -4, -2, 0, 2, 4, 6 };
            int rIdx = ttsRateBox != null ? ttsRateBox.SelectedIndex : 2;
            int rateVal = (rIdx >= 0 && rIdx < rates.Length) ? rates[rIdx] : 0;

            string safeTitle = FileCatalogUtil.SanitizePathSegment(ttsTitleBox.Text.Trim());
            if (string.IsNullOrEmpty(safeTitle)) safeTitle = "document";
            string outDir = "";
            try { outDir = GetDownloadsDir(); }
            catch (Exception ex)
            {
                ttsStatusLabel.Text = ClassifyWindowsError(ex, "Downloads folder");
                return;
            }
            string outPath = Path.Combine(outDir, "cleansearch_" + safeTitle + ".wav");
            int dup = 2;
            while (File.Exists(outPath))
            {
                outPath = Path.Combine(outDir, "cleansearch_" + safeTitle + "_" + dup + ".wav");
                dup++;
            }

            ttsExportWavBtn.Enabled = false;
            ttsStatusLabel.Text = "Rendering .WAV audio...";
            Task.Run(delegate
            {
                string error = null;
                try
                {
                    using (var expSynth = new SpeechSynthesizer())
                    {
                        if (!string.IsNullOrEmpty(selectedVoice))
                        {
                            try { expSynth.SelectVoice(selectedVoice); } catch { }
                        }
                        expSynth.Rate = rateVal;
                        expSynth.SetOutputToWaveFile(outPath);
                        expSynth.Speak(text);
                        expSynth.SetOutputToNull();
                    }
                }
                catch (Exception ex)
                {
                    error = ClassifyWindowsError(ex, "WAV export");
                    try { if (File.Exists(outPath)) File.Delete(outPath); } catch { }
                }
                if (this.IsDisposed) return;
                this.BeginInvoke(new Action(delegate
                {
                    if (this.IsDisposed) return;
                    ttsExportWavBtn.Enabled = true;
                    if (error == null)
                    {
                        ttsStatusLabel.Text = "Saved WAV audio -> " + outPath;
                        statusLabel.Text = "Exported TTS audio: " + outPath;
                    }
                    else
                    {
                        ttsStatusLabel.Text = "WAV export failed: " + error;
                    }
                }));
            });
        }

        private static string StripHtmlForTts(string html)
        {
            if (string.IsNullOrEmpty(html)) return "";
            string s = Regex.Replace(html, @"<(script|style|noscript|svg)[^>]*>[\s\S]*?</\1>", " ", RegexOptions.IgnoreCase);
            s = Regex.Replace(s, @"<(br|p|div|li|h[1-6]|tr)[^>]*>", "\r\n", RegexOptions.IgnoreCase);
            s = Regex.Replace(s, @"<[^>]+>", " ");
            s = WebUtility.HtmlDecode(s);
            s = Regex.Replace(s, @"[ \t]+", " ");
            s = Regex.Replace(s, @"(\r\n){3,}", "\r\n\r\n");
            return s.Trim();
        }

        private static string ExtractPdfTextFromBytes(byte[] bytes)
        {
            if (bytes == null || bytes.Length < 16) return "";
            string latin = Encoding.GetEncoding("ISO-8859-1").GetString(bytes);
            if (!latin.Substring(0, Math.Min(1024, latin.Length)).Contains("%PDF-")) return "";

            var sb = new StringBuilder();
            byte[] sKey = Encoding.ASCII.GetBytes("stream");
            byte[] eKey = Encoding.ASCII.GetBytes("endstream");
            int pos = 0;
            while (pos < bytes.Length)
            {
                int sIdx = IndexOfBytesCs(bytes, sKey, pos);
                if (sIdx < 0) break;
                int prev = sIdx > 0 ? bytes[sIdx - 1] : (byte)' ';
                int start = sIdx + sKey.Length;
                if (prev == (byte)'d' || start >= bytes.Length) { pos = start; continue; }
                if (bytes[start] == (byte)'\r' && start + 1 < bytes.Length && bytes[start + 1] == (byte)'\n') start += 2;
                else if (bytes[start] == (byte)'\n' || bytes[start] == (byte)'\r') start += 1;
                else { pos = start; continue; }

                int eIdx = IndexOfBytesCs(bytes, eKey, start);
                if (eIdx < 0) break;
                int end = eIdx;
                if (end > start && bytes[end - 1] == (byte)'\n') end--;
                if (end > start && bytes[end - 1] == (byte)'\r') end--;

                int dWin = Math.Max(0, sIdx - 512);
                string dict = Encoding.GetEncoding("ISO-8859-1").GetString(bytes, dWin, sIdx - dWin);
                bool isFlate = dict.Contains("/FlateDecode");
                bool isImage = dict.Contains("/DCTDecode") || dict.Contains("/Subtype /Image") || dict.Contains("/Subtype/Image");
                if (!isImage && end > start)
                {
                    byte[] decoded = null;
                    if (isFlate && end - start > 2)
                    {
                        try
                        {
                            using (var ms = new MemoryStream(bytes, start + 2, end - start - 2))
                            using (var ds = new DeflateStream(ms, CompressionMode.Decompress))
                            using (var outMs = new MemoryStream())
                            {
                                byte[] buf = new byte[4096];
                                int read;
                                while ((read = ds.Read(buf, 0, buf.Length)) > 0 && outMs.Length < 4 * 1024 * 1024)
                                    outMs.Write(buf, 0, read);
                                decoded = outMs.ToArray();
                            }
                        }
                        catch { decoded = null; }
                    }
                    else
                    {
                        decoded = new byte[end - start];
                        Buffer.BlockCopy(bytes, start, decoded, 0, decoded.Length);
                    }
                    if (decoded != null)
                    {
                        string content = Encoding.GetEncoding("ISO-8859-1").GetString(decoded);
                        if (content.Contains("BT") && content.Contains("ET"))
                        {
                            foreach (Match m in Regex.Matches(content, @"\(([^()\\]*(?:\\.[^()\\]*)*)\)"))
                            {
                                string lit = m.Groups[1].Value
                                    .Replace("\\n", "\r\n").Replace("\\r", "\r\n")
                                    .Replace("\\t", " ").Replace("\\(", "(").Replace("\\)", ")").Replace("\\\\", "\\");
                                sb.Append(lit);
                            }
                            sb.Append("\r\n");
                        }
                    }
                }
                pos = eIdx + eKey.Length;
            }
            return Regex.Replace(sb.ToString(), @"[ \t]+", " ").Trim();
        }

        private static int IndexOfBytesCs(byte[] haystack, byte[] needle, int start)
        {
            int limit = haystack.Length - needle.Length;
            for (int i = start; i <= limit; i++)
            {
                bool ok = true;
                for (int j = 0; j < needle.Length; j++)
                {
                    if (haystack[i + j] != needle[j]) { ok = false; break; }
                }
                if (ok) return i;
            }
            return -1;
        }

        private void DisposeTts()
        {
            try
            {
                if (ttsSynth != null)
                {
                    ttsSynth.SpeakAsyncCancelAll();
                    ttsSynth.Dispose();
                    ttsSynth = null;
                }
            }
            catch { }
        }

        private static string ClassifyWindowsError(Exception ex, string context)
        {
            if (ex == null) return context + " failed unexpectedly.";
            if (ex is OutOfMemoryException)
                return context + " exceeded available memory. Try a smaller file or shorter document.";
            if (ex is UnauthorizedAccessException)
                return "Access denied during " + context + ". Check folder permissions.";
            var wex = ex as WebException;
            if (wex != null)
            {
                var resp = wex.Response as HttpWebResponse;
                if (resp != null)
                {
                    int code = (int)resp.StatusCode;
                    if (code == 401) return context + " requires authentication (HTTP 401).";
                    if (code == 403) return context + " blocked automated access (HTTP 403).";
                    if (code == 404) return context + " was not found (HTTP 404).";
                    if (code == 429) return context + " was rate-limited (HTTP 429). Retry shortly.";
                    if (code >= 500) return context + " hit a temporary server error (HTTP " + code + ").";
                    return context + " returned HTTP " + code + ".";
                }
                if (wex.Status == WebExceptionStatus.NameResolutionFailure)
                    return "Could not resolve host for " + context + ". Check your internet connection.";
                if (wex.Status == WebExceptionStatus.Timeout)
                    return "Timed out waiting for " + context + ".";
                if (wex.Status == WebExceptionStatus.TrustFailure || wex.Status == WebExceptionStatus.SecureChannelFailure)
                    return "Secure TLS/SSL connection failed during " + context + ".";
                return "Network error during " + context + ": " + wex.Message;
            }
            if (ex is IOException)
            {
                string m = ex.Message ?? "";
                if (m.IndexOf("space", StringComparison.OrdinalIgnoreCase) >= 0)
                    return "Not enough disk space for " + context + ".";
                return context + " I/O error: " + m;
            }
            return context + " error: " + ex.Message;
        }

        private static string WriteCrashLog(Exception ex, string source)
        {
            try
            {
                string dir = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "CleanSearch");
                Directory.CreateDirectory(dir);
                string logPath = Path.Combine(dir, "crash.log");
                string entry = DateTime.Now.ToString("yyyy-MM-dd HH:mm:ss", CultureInfo.InvariantCulture)
                    + " [" + source + "]\r\n" + (ex != null ? ex.ToString() : "Unknown error") + "\r\n\r\n";
                File.AppendAllText(logPath, entry);
                return logPath;
            }
            catch
            {
                return "";
            }
        }

        [STAThread]
        public static void Main()
        {
            Application.SetUnhandledExceptionMode(UnhandledExceptionMode.CatchException);
            Application.ThreadException += delegate(object sender, ThreadExceptionEventArgs e)
            {
                string logPath = WriteCrashLog(e.Exception, "UI Thread");
                string msg = ClassifyWindowsError(e.Exception, "CleanSearch");
                if (!string.IsNullOrEmpty(logPath)) msg += "\r\n\r\nDiagnostics saved to:\r\n" + logPath;
                MessageBox.Show(msg, "CleanSearch Recovered Error", MessageBoxButtons.OK, MessageBoxIcon.Warning);
            };
            AppDomain.CurrentDomain.UnhandledException += delegate(object sender, UnhandledExceptionEventArgs e)
            {
                var ex = e.ExceptionObject as Exception;
                string logPath = WriteCrashLog(ex, "Background Thread");
                if (!string.IsNullOrEmpty(logPath) && e.IsTerminating)
                {
                    MessageBox.Show("An unexpected error occurred. Diagnostics saved to:\r\n" + logPath, "CleanSearch Fatal Error", MessageBoxButtons.OK, MessageBoxIcon.Error);
                }
            };
            Application.EnableVisualStyles();
            Application.SetCompatibleTextRenderingDefault(false);
            Application.Run(new CleanSearchForm());
        }
    }
}
