import { NextResponse } from "next/server";
import { connectDB } from "@/lib/db";
import Notification from "@/models/Notification";
import { withApiErrors } from "@/lib/apiError";
import { requireAdmin } from "@/lib/requireAdmin";
import { parseOrThrow, createNotificationSchema } from "@/lib/validation";
import { requireAuthUser } from "@/lib/mobileAuth";
import { attachVisuals } from "@/lib/notificationVisuals";

const PAGE_SIZE = 20;

export const GET = withApiErrors(async (req: Request) => {
  const authUser = await requireAuthUser(req);

  const { searchParams } = new URL(req.url);
  const before = searchParams.get("before"); // createdAt ISO du dernier élément déjà chargé

  await connectDB();
  const query: Record<string, unknown> = { recipient: authUser.id };
  if (before) query.createdAt = { $lt: new Date(before) };

  // On demande une page de plus que nécessaire pour savoir s'il reste
  // du contenu à charger, sans compter toutes les notifications de la personne.
  // `unreadCount`, lui, est le total des non lues toutes pages confondues :
  // compter sur la seule page chargée sous-estimait la cloche dès qu'une
  // personne en avait plus de vingt. Servi par l'index { recipient, read }.
  const [page, unreadCount] = await Promise.all([
    Notification.find(query).sort({ createdAt: -1 }).limit(PAGE_SIZE + 1).lean(),
    Notification.countDocuments({ recipient: authUser.id, read: false }),
  ]);

  const hasMore = page.length > PAGE_SIZE;
  // L'affichage montre la pochette ou la photo de ce dont parle la
  // notification ; celles qui n'en portent pas la retrouvent ici, à partir
  // de leur lien, en une requête par famille d'objets.
  const notifications = await attachVisuals(page.slice(0, PAGE_SIZE));

  return NextResponse.json({ notifications, hasMore, unreadCount });
});

// Supprime définitivement toutes les notifications de l'utilisateur courant.
export const DELETE = withApiErrors(async (req: Request) => {
  const authUser = await requireAuthUser(req);

  await connectDB();
  await Notification.deleteMany({ recipient: authUser.id });

  return NextResponse.json({ message: "Toutes les notifications ont été supprimées." });
});

// Toutes les créations internes (nouveau son publié, nouvel abonné, etc.)
// passent par lib/notify.ts, qui appelle Notification.create() directement
// sans transiter par cette route HTTP. Cette route n'a donc aucun
// consommateur légitime et ne doit surtout pas être ouverte au public :
// sans authentification, n'importe qui pourrait spammer un utilisateur
// arbitraire avec une notification forgée (ex: fausse notif "paiement"
// avec un lien de phishing). Réservée aux admins par précaution.
export const POST = withApiErrors(async (req: Request) => {
  await requireAdmin(req);
  const { recipient, type, title, message, link } = parseOrThrow(createNotificationSchema, await req.json());

  await connectDB();
  const notification = await Notification.create({ recipient, type, title, message, link });
  return NextResponse.json({ notification }, { status: 201 });
});
