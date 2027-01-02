interface WelcomeHeroScreenProps {
  onGetStarted: () => void;
}

export function WelcomeHeroScreen({ onGetStarted }: WelcomeHeroScreenProps) {
  return (
    <div className="welcome-hero-page">
      <div className="welcome-hero-card">
        <img
          src="/images/aloo-paratha.jpg"
          alt="Delicious Indian vegetarian meal"
          className="welcome-hero-bg"
        />
        <div className="welcome-hero-overlay" />

        <div className="welcome-hero-top">
          <div className="welcome-brand-pill">
            <img src="/favicon.svg" alt="VeggieVoice AI" width={20} height={20} />
            <span>VeggieVoice AI</span>
          </div>
        </div>

        <div className="welcome-hero-content">
          <h1 className="welcome-hero-title">
            Find &amp; Cook
            <br />
            Your Meal Idea
            <br />
            <span className="welcome-hero-accent">By Voice</span>
          </h1>
          <p className="welcome-hero-subtitle">
            Speak your ingredients or ask any vegetarian recipe in English, Hindi, Marathi, or Hinglish.
          </p>
          <button
            type="button"
            className="welcome-get-started-btn"
            onClick={onGetStarted}
          >
            Get Started
          </button>
        </div>
      </div>
    </div>
  );
}
