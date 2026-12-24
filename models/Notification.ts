import { Schema, models, model, Types, Model } from "mongoose";

export type NotificationType =
  | "new_song"      // un artiste suivi publie un son
  | "new_follower"  // nouvel abonné (à un artiste, ou entre membres)
  | "playlist"      // playlist collaborative : arrivée d'un collaborateur, titres ajoutés
  | "like"          // quelqu'un a aimé un morceau de l'utilisateur
  | "comment"       // commentaire sur un son de l'utilisateur
  | "event"         // nouvel évènement d'un artiste suivi
  | "payment"       // confirmation / échec de paiement
  | "message"       // message privé reçu, hors de l'application
  | "system";       // annonce de la plateforme

export interface INotification {
  recipient: Types.ObjectId;
  type: NotificationType;
  title: string;
  message: string;
  link?: string; // ex: /son/:id, /evenements/:id
  imageUrl?: string; // pochette de son/album ou avatar de l'utilisateur à l'origine de l'action
  /** « riche » : message mis en forme (annonces, lib/annonceTexte.ts) ; absent : texte brut. */
  format?: "texte" | "riche";
  read: boolean;
  createdAt: Date;
}

const NotificationSchema = new Schema<INotification>({
  recipient: { type: Schema.Types.ObjectId, ref: "User", required: true, index: true },
  type: {
    type: String,
    enum: ["new_song", "new_follower", "playlist", "like", "comment", "event", "payment", "message", "system"],
    required: true,
  },
  title: { type: String, required: true },
  message: { type: String, required: true },
  link: { type: String },
  imageUrl: { type: String },
  format: { type: String, enum: ["texte", "riche"] },
  read: { type: Boolean, default: false },
  createdAt: { type: Date, default: Date.now },
});

// Le compteur de la cloche (GET /api/notifications, `unreadCount`) compte
// les non lues de la personne à chaque rafraîchissement : avec le seul index
// sur `recipient`, il relirait toutes ses notifications pour filtrer `read`.
NotificationSchema.index({ recipient: 1, read: 1 });

export default (models.Notification as Model<INotification>) || model<INotification>("Notification", NotificationSchema);
