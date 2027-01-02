import { useEffect, useMemo, useState } from "react";
import { RecommendedRecipe } from "../types/recipe";

type DishVisualType = "CURRY" | "RICE" | "STIR_FRY" | "BREAKFAST" | "PANEER" | "DAL";

/**
 * Maps built-in demo recipe IDs/names to local filenames under `public/images/`.
 * Add your own `.jpg` or `.png` images in `webapp/public/images/` using these slugs.
 */
const DEMO_DISH_IMAGE_SLUGS: Record<string, string> = {
  aloo_tamatar: "aloo-tamatar",
  "aloo tamatar": "aloo-tamatar",
  aloo_gobi: "aloo-gobi",
  "aloo gobi": "aloo-gobi",
  veg_pulao: "veg-pulao",
  "veg pulao": "veg-pulao",
  masala_bhindi: "masala-bhindi",
  "masala bhindi": "masala-bhindi",
  paneer_bhurji: "paneer-bhurji",
  "paneer bhurji": "paneer-bhurji",
  vegetable_upma: "vegetable-upma",
  "vegetable upma": "vegetable-upma",
  upma: "vegetable-upma",
  poha: "poha",
  mixed_veg_curry: "mixed-veg-curry",
  "mixed vegetable curry": "mixed-veg-curry",
  capsicum_masala: "capsicum-masala",
  "capsicum masala": "capsicum-masala",
  tomato_rice: "tomato-rice",
  "tomato rice": "tomato-rice",
  palak_paneer: "palak-paneer",
  "palak paneer": "palak-paneer",
  dal_tadka: "dal-tadka",
  "dal tadka": "dal-tadka",
  aloo_paratha: "aloo-paratha",
  "aloo paratha": "aloo-paratha",
  masala_maggi: "masala-maggi",
  "masala maggi": "masala-maggi",
  "masala maggie": "masala-maggi",
};

function toImageSlug(raw: string): string {
  return raw
    .trim()
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, "-")
    .replace(/^-+|-+$/g, "");
}

function buildImageCandidates(recipe: RecommendedRecipe): string[] {
  const candidates: string[] = [];
  const normId = recipe.id.trim().toLowerCase();
  const normName = recipe.name.trim().toLowerCase();

  let mappedSlug =
    DEMO_DISH_IMAGE_SLUGS[normId] ||
    DEMO_DISH_IMAGE_SLUGS[normName];

  if (!mappedSlug) {
    for (const [key, slug] of Object.entries(DEMO_DISH_IMAGE_SLUGS)) {
      if (key.includes(" ") && normName.includes(key)) {
        mappedSlug = slug;
        break;
      }
    }
  }

  mappedSlug = mappedSlug || toImageSlug(recipe.name);

  if (mappedSlug) {
    candidates.push(`/images/${mappedSlug}.jpg`);
    candidates.push(`/images/${mappedSlug}.png`);
    candidates.push(`/images/${mappedSlug}.webp`);
  }

  if (recipe.image_url) {
    candidates.push(recipe.image_url);
  }

  return Array.from(new Set(candidates));
}

function inferVisualType(name: string): DishVisualType {
  const lower = name.toLowerCase();
  if (lower.includes("paneer") || lower.includes("palak")) return "PANEER";
  if (lower.includes("rice") || lower.includes("pulao") || lower.includes("biryani")) return "RICE";
  if (lower.includes("dal") || lower.includes("lentil") || lower.includes("khichdi")) return "DAL";
  if (lower.includes("poha") || lower.includes("upma") || lower.includes("chutney") || lower.includes("dosa")) return "BREAKFAST";
  if (lower.includes("fry") || lower.includes("bhindi") || lower.includes("gobi") || lower.includes("bhurji")) return "STIR_FRY";
  return "CURRY";
}

const CONTAINER_TINTS: Record<DishVisualType, string> = {
  CURRY: "#F9ECE2",
  RICE: "#F6F1E2",
  STIR_FRY: "#E7F2EA",
  BREAKFAST: "#FBF3DC",
  PANEER: "#E5F1E8",
  DAL: "#FAF0DA",
};

interface DishIllustrationProps {
  recipe: RecommendedRecipe;
  size?: number;
  height?: number;
}

export function DishIllustration({ recipe, size = 76, height }: DishIllustrationProps) {
  const type = inferVisualType(recipe.name);
  const bg = CONTAINER_TINTS[type];
  const candidates = useMemo(() => buildImageCandidates(recipe), [recipe]);
  const [candidateIndex, setCandidateIndex] = useState(0);

  useEffect(() => {
    setCandidateIndex(0);
  }, [candidates]);

  const activeImageSrc = candidates[candidateIndex];

  return (
    <div
      className="dish-illustration"
      style={{
        backgroundColor: bg,
        width: height ? "100%" : size,
        height: height ?? size,
      }}
      aria-label={recipe.name}
    >
      {activeImageSrc ? (
        <img
          src={activeImageSrc}
          alt={recipe.name}
          className="dish-illustration-img"
          loading="lazy"
          onError={() => setCandidateIndex((idx) => idx + 1)}
        />
      ) : (
        <svg viewBox="0 0 96 96" width={height ? 96 : size * 0.78} height={height ? 96 : size * 0.78}>
          <circle cx="48" cy="48" r="36" fill="#E9E3D5" />
          <circle cx="48" cy="48" r="31" fill="#FFFFFF" />
          {type === "CURRY" && (
            <>
              <circle cx="48" cy="48" r="26" fill="#D96B27" />
              <rect x="34" y="35" width="16" height="13" rx="3" fill="#F4C77B" />
              <rect x="50" y="48" width="15" height="12" rx="3" fill="#F4C77B" />
              <circle cx="57" cy="36" r="4" fill="#B8441E" />
              <circle cx="36" cy="56" r="4.5" fill="#B8441E" />
              <path d="M48 43c-3 0-5 2-5 5 2.5 0 4.5-1.5 5-5z" fill="#2B6E44" />
              <path d="M48 43c3 0 5 2 5 5-2.5 0-4.5-1.5-5-5z" fill="#3C8D58" />
            </>
          )}
          {type === "RICE" && (
            <>
              <circle cx="48" cy="48" r="26" fill="#F4DFB6" />
              <rect x="35" y="36" width="6" height="5" fill="#E28743" />
              <rect x="54" y="40" width="6" height="5" fill="#E28743" />
              <rect x="42" y="56" width="6" height="5" fill="#E28743" />
              <circle cx="49" cy="33" r="3.5" fill="#2B6E44" />
              <circle cx="36" cy="52" r="3.5" fill="#2B6E44" />
              <circle cx="56" cy="55" r="3.5" fill="#2B6E44" />
              <rect x="44" y="44" width="7" height="3" fill="#FFFFFF" />
              <rect x="47" y="50" width="6" height="2.5" fill="#FFFFFF" />
            </>
          )}
          {type === "STIR_FRY" && (
            <>
              <circle cx="48" cy="48" r="26" fill="#FBF6EC" />
              <rect x="33" y="38" width="11" height="6" fill="#2B6E44" />
              <rect x="50" y="52" width="12" height="6" fill="#2B6E44" />
              <rect x="50" y="34" width="10" height="8" fill="#E5A93B" />
              <rect x="35" y="51" width="10" height="8" fill="#E5A93B" />
              <circle cx="45" cy="44" r="4" fill="#C8532B" />
            </>
          )}
          {type === "BREAKFAST" && (
            <>
              <circle cx="48" cy="48" r="26" fill="#F4C95D" />
              <circle cx="39" cy="40" r="3" fill="#9E5A2A" />
              <circle cx="56" cy="47" r="3" fill="#9E5A2A" />
              <circle cx="44" cy="57" r="3" fill="#9E5A2A" />
              <path d="M48 36c-3 0-5 2-5 5 2.5 0 4.5-1.5 5-5z" fill="#2B6E44" />
              <path d="M50 36c3 0 5 2 5 5-2.5 0-4.5-1.5-5-5z" fill="#2B6E44" />
            </>
          )}
          {type === "PANEER" && (
            <>
              <circle cx="48" cy="48" r="26" fill="#488A5B" />
              <rect x="34" y="35" width="11" height="11" fill="#FFFDF7" />
              <rect x="51" y="36" width="10" height="10" fill="#FFFDF7" />
              <rect x="41" y="50" width="12" height="11" fill="#FFFDF7" />
              <circle cx="57" cy="54" r="3.5" fill="#D96B27" />
            </>
          )}
          {type === "DAL" && (
            <>
              <circle cx="48" cy="48" r="26" fill="#E8B038" />
              <path d="M38 44c4-5 16-5 20 0-4 3-16 3-20 0z" fill="#B8441E" />
              <path d="M48 37c-2.5 0-4.5 1.8-4.5 4.2 2.2 0 4-1.3 4.5-4.2z" fill="#2B6E44" />
            </>
          )}
        </svg>
      )}
    </div>
  );
}
