import { useState } from 'react';
import { App } from 'antd';
import { errorMessage } from '@/shared/api/http';
import { campaignsApi, type CampaignDetail } from '../api/campaignsApi';
import { CampaignDetailDrawer } from './CampaignDetailDrawer';
import { CampaignWizard } from './CampaignWizard';
import { CloneForm } from './CloneForm';

/** Estado compartilhado pelas telas: detalhe aberto e assistente de criação/edição. */
export function useCampaignManager() {
  const { message } = App.useApp();
  const [detailId, setDetailId] = useState<string>();
  const [wizard, setWizard] = useState<{ key: number; campaign?: CampaignDetail; clone?: boolean } | null>(null);

  const Form = wizard?.clone || wizard?.campaign?.summary.scheduleType === 'CLONE' ? CloneForm : CampaignWizard;

  const element = (
    <>
      {detailId && (
        <CampaignDetailDrawer key={detailId} id={detailId} onClose={() => setDetailId(undefined)}
          onEdit={(campaign) => setWizard({ key: Date.now(), campaign })} />
      )}
      {wizard && (
        <Form key={wizard.key} campaign={wizard.campaign} onClose={(saved) => {
          setWizard(null);
          if (saved) setDetailId(saved.summary.id);
        }} />
      )}
    </>
  );

  return {
    element,
    openDetail: setDetailId,
    /** Abre a edição a partir das listas, que só têm o resumo da campanha. */
    edit: (id: string) => {
      campaignsApi.get(id).then(
        (campaign) => setWizard({ key: Date.now(), campaign }),
        (e: unknown) => void message.error(errorMessage(e)));
    },
    create: () => setWizard({ key: Date.now() }),
    createClone: () => setWizard({ key: Date.now(), clone: true }),
  };
}
